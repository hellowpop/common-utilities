package com.inzent.apim.utilities.http2mock;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hazelcast.collection.IQueue;
import com.hazelcast.config.Config;
import com.hazelcast.config.JoinConfig;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.topic.ITopic;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = {"mock.http.port=0", "mock.services.netty.enabled=false", "mock.services.response.enabled=false"})
@AutoConfigureMockMvc
class HazelcastResourcesTest
{
	private static final String URL = "/test/server-resources/hazelcast";
	private static final ObjectMapper JSON = new ObjectMapper();

	@Autowired
	private MockMvc mvc;

	@Test
	void listsDistributedObjectMetadataFromAnActualMember() throws Exception
	{
		HazelcastInstance member = startMember();
		try
		{
			member.getQueue("orders").offer("private value");
			member.getMap("cache").put("private key", "private value");
			int port = member.getCluster().getLocalMember().getAddress().getPort();
			MvcResult result = this.post("http://localhost", """
					{"clusterName":"resource-grid-test","addresses":["127.0.0.1:%d"],"connectTimeoutSeconds":5}
					""".formatted(port));
			Assertions.assertThat(result.getResponse().getStatus()).isEqualTo(200);
			JsonNode objects = JSON.readTree(result.getResponse().getContentAsString());
			Assertions.assertThat(objects.size()).isEqualTo(2);
			Assertions.assertThat(objects.get(0).path("name").asText()).isEqualTo("cache");
			Assertions.assertThat(objects.get(0).path("serviceName").asText()).isEqualTo("hz:impl:mapService");
			Assertions.assertThat(objects.get(1).path("name").asText()).isEqualTo("orders");
			Assertions.assertThat(objects.get(1).path("serviceName").asText()).isEqualTo("hz:impl:queueService");
			Assertions.assertThat(objects.get(1).path("kind").asText()).isEqualTo("QUEUE");
			Assertions.assertThat(result.getResponse().getContentAsString()).doesNotContain("private");
			Assertions.assertThat(member.getQueue("orders").size()).isEqualTo(1);
		}
		finally
		{
			member.shutdown();
		}
	}

	@Test
	void performsOperationsOnTheSelectedDistributedObjects() throws Exception
	{
		HazelcastInstance member = startMember();
		try
		{
			IMap<String, String> map = member.getMap("shared");
			map.set("existing", "before");
			IQueue<String> queue = member.getQueue("shared");
			for (int i = 0; i < 12; i++)
				queue.offer("item-" + i);
			ITopic<String> topic = member.getTopic("shared");
			LinkedBlockingQueue<String> received = new LinkedBlockingQueue<>();
			topic.addMessageListener(message -> received.add(message.getMessageObject()));

			Assertions.assertThat(this.operation(member, "hz:impl:mapService", "MAP_GET", Map.of("key", "existing")).path("value").asText()).isEqualTo("before");
			Assertions.assertThat(this.operation(member, "hz:impl:mapService", "MAP_GET", Map.of("key", "missing")).path("found").asBoolean()).isFalse();
			this.operation(member, "hz:impl:mapService", "MAP_PUT", Map.of("key", "existing", "value", "after"));
			Assertions.assertThat(map.get("existing")).isEqualTo("after");

			JsonNode sample = this.operation(member, "hz:impl:queueService", "QUEUE_SAMPLE", Map.of());
			Assertions.assertThat(sample.path("count").asInt()).isEqualTo(12);
			Assertions.assertThat(sample.path("samples").size()).isEqualTo(10);
			Assertions.assertThat(sample.path("samples").get(0).asText()).isEqualTo("item-0");
			Assertions.assertThat(sample.path("samples").get(9).asText()).isEqualTo("item-9");
			Assertions.assertThat(queue.size()).isEqualTo(12);
			Assertions.assertThat(queue.peek()).isEqualTo("item-0");

			queue.addAll(Collections.nCopies(989, "extra"));
			JsonNode largeSample = this.operation(member, "hz:impl:queueService", "QUEUE_SAMPLE", Map.of());
			Assertions.assertThat(largeSample.path("count").asInt()).isEqualTo(1001);
			Assertions.assertThat(largeSample.path("headOnly").asBoolean()).isTrue();
			Assertions.assertThat(largeSample.path("samples").size()).isEqualTo(1);
			Assertions.assertThat(largeSample.path("samples").get(0).asText()).isEqualTo("item-0");
			Assertions.assertThat(queue.size()).isEqualTo(1001);

			this.operation(member, "hz:impl:topicService", "TOPIC_PUBLISH", Map.of("value", "hello"));
			Assertions.assertThat(received.poll(5, TimeUnit.SECONDS)).isEqualTo("hello");
		}
		finally
		{
			member.shutdown();
		}
	}

	private static HazelcastInstance startMember()
	{
		Config config = new Config().setClusterName("resource-grid-test")
				.setProperty("hazelcast.phone.home.enabled", "false")
				.setProperty("hazelcast.logging.type", "none");
		config.getNetworkConfig().setPort(0).setPortAutoIncrement(false).getInterfaces().setEnabled(true).addInterface("127.0.0.1");
		JoinConfig join = config.getNetworkConfig().getJoin();
		join.getAutoDetectionConfig().setEnabled(false);
		join.getMulticastConfig().setEnabled(false);
		return Hazelcast.newHazelcastInstance(config);
	}

	private JsonNode operation(HazelcastInstance member, String serviceName, String operation, Map<String, String> data) throws Exception
	{
		int port = member.getCluster().getLocalMember().getAddress().getPort();
		Map<String, Object> body = Map.of("connection", Map.of("clusterName", "resource-grid-test", "addresses", List.of("127.0.0.1:" + port), "connectTimeoutSeconds", 5),
				"name", "shared", "serviceName", serviceName, "operation", operation, "data", data);
		MvcResult result = this.mvc.perform(MockMvcRequestBuilders.post(URL + "/object").header("Origin", "http://localhost")
				.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body))).andReturn();
		Assertions.assertThat(result.getResponse().getStatus()).withFailMessage(result.getResponse().getContentAsString()).isEqualTo(200);
		return JSON.readTree(result.getResponse().getContentAsString());
	}

	@Test
	void rejectsCrossOriginAndInvalidEndpoints() throws Exception
	{
		String request = """
				{"clusterName":"dev","addresses":["127.0.0.1/path"],"connectTimeoutSeconds":5}
				""";
		Assertions.assertThat(this.post("http://other.invalid", request).getResponse().getStatus()).isEqualTo(403);
		Assertions.assertThat(this.post("http://localhost", request).getResponse().getStatus()).isEqualTo(400);
		String publish = """
				{"connection":%s,"name":"target","serviceName":"hz:impl:topicService","operation":"TOPIC_PUBLISH","data":{"value":"example"}}
				""".formatted(request);
		MvcResult rejected = this.mvc.perform(MockMvcRequestBuilders.post(URL + "/object").header("Origin", "http://other.invalid")
				.contentType(MediaType.APPLICATION_JSON).content(publish)).andReturn();
		Assertions.assertThat(rejected.getResponse().getStatus()).isEqualTo(403);
	}

	private MvcResult post(String origin, String body) throws Exception
	{
		return this.mvc.perform(MockMvcRequestBuilders.post(URL).header("Origin", origin).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}
}
