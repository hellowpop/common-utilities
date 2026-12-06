package com.inzent.apim.utilities.http2mock;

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
import com.hazelcast.config.Config;
import com.hazelcast.config.JoinConfig;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = {"mock.http.port=0", "mock.services.netty.enabled=false", "mock.services.response.enabled=false"})
@AutoConfigureMockMvc
class HazelcastResourcesTest
{
	private static final String URL = "/test/server-resources/hazelcast";

	@Autowired
	private MockMvc mvc;

	@Test
	void listsDistributedObjectMetadataFromAnActualMember() throws Exception
	{
		Config config = new Config().setClusterName("resource-grid-test")
				.setProperty("hazelcast.phone.home.enabled", "false")
				.setProperty("hazelcast.logging.type", "none");
		config.getNetworkConfig().setPort(0).setPortAutoIncrement(false).getInterfaces().setEnabled(true).addInterface("127.0.0.1");
		JoinConfig join = config.getNetworkConfig().getJoin();
		join.getAutoDetectionConfig().setEnabled(false);
		join.getMulticastConfig().setEnabled(false);
		HazelcastInstance member = Hazelcast.newHazelcastInstance(config);
		try
		{
			member.getQueue("orders").offer("private value");
			member.getMap("cache").put("private key", "private value");
			int port = member.getCluster().getLocalMember().getAddress().getPort();
			MvcResult result = this.post("http://localhost", """
					{"clusterName":"resource-grid-test","addresses":["127.0.0.1:%d"],"connectTimeoutSeconds":5}
					""".formatted(port));
			Assertions.assertThat(result.getResponse().getStatus()).isEqualTo(200);
			JsonNode objects = new ObjectMapper().readTree(result.getResponse().getContentAsString());
			Assertions.assertThat(objects.size()).isEqualTo(2);
			Assertions.assertThat(objects.get(0).path("name").asText()).isEqualTo("cache");
			Assertions.assertThat(objects.get(0).path("serviceName").asText()).isEqualTo("hz:impl:mapService");
			Assertions.assertThat(objects.get(1).path("name").asText()).isEqualTo("orders");
			Assertions.assertThat(objects.get(1).path("serviceName").asText()).isEqualTo("hz:impl:queueService");
			Assertions.assertThat(result.getResponse().getContentAsString()).doesNotContain("private");
			Assertions.assertThat(member.getQueue("orders").size()).isEqualTo(1);
		}
		finally
		{
			member.shutdown();
		}
	}

	@Test
	void rejectsCrossOriginAndInvalidEndpoints() throws Exception
	{
		String request = """
				{"clusterName":"dev","addresses":["127.0.0.1/path"],"connectTimeoutSeconds":5}
				""";
		Assertions.assertThat(this.post("http://other.invalid", request).getResponse().getStatus()).isEqualTo(403);
		Assertions.assertThat(this.post("http://localhost", request).getResponse().getStatus()).isEqualTo(400);
	}

	private MvcResult post(String origin, String body) throws Exception
	{
		return this.mvc.perform(MockMvcRequestBuilders.post(URL).header("Origin", origin).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
	}
}
