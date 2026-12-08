package com.inzent.apim.utilities.http2mock;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.collection.IQueue;
import com.hazelcast.core.DistributedObject;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.topic.ITopic;

record HazelcastObjectRequest(HazelcastResourcesController.Connection connection, String name, String serviceName, Operation operation, Map<String, String> data)
{
	private static final int MAX_KEY_LENGTH = 4096;
	private static final int MAX_TEXT_LENGTH = 65536;
	private static final int PREVIEW_LENGTH = 8192;
	private static final int SAMPLE_SIZE = 10;
	private static final int MAX_QUEUE_SNAPSHOT = 1000;

	enum Kind
	{
		MAP, QUEUE, TOPIC, OTHER;

		static Kind of(DistributedObject object)
		{
			if (object instanceof IMap<?, ?>)
				return MAP;
			if (object instanceof IQueue<?>)
				return QUEUE;
			if (object instanceof ITopic<?>)
				return TOPIC;
			return OTHER;
		}
	}

	enum Operation
	{
		MAP_GET(Kind.MAP), MAP_PUT(Kind.MAP), QUEUE_SAMPLE(Kind.QUEUE), TOPIC_PUBLISH(Kind.TOPIC);

		private final Kind kind;

		Operation(Kind kind)
		{
			this.kind = kind;
		}
	}

	ClientConfig toConfig()
	{
		if (this.connection == null || this.name == null || this.serviceName == null || this.serviceName.isBlank() || this.operation == null)
			throw new IllegalArgumentException("연결 설정, 객체와 작업을 지정하세요.");
		if (this.operation.kind == Kind.MAP)
			this.requireField("key", MAX_KEY_LENGTH, false, "키를 1~4,096자로 입력하세요.");
		if (this.operation == Operation.MAP_PUT)
			this.requireField("value", MAX_TEXT_LENGTH, true, "값을 최대 65,536자로 입력하세요.");
		if (this.operation == Operation.TOPIC_PUBLISH)
			this.requireField("value", MAX_TEXT_LENGTH, false, "메시지를 1~65,536자로 입력하세요.");
		return this.connection.toConfig();
	}

	private void requireField(String name, int maxLength, boolean allowEmpty, String message)
	{
		String value = this.data == null ? null : this.data.get(name);
		if (value == null || value.length() > maxLength || (!allowEmpty && value.isEmpty()))
			throw new IllegalArgumentException(message);
	}

	Object execute(HazelcastInstance client)
	{
		DistributedObject selected = client.getDistributedObjects().stream()
				.filter(object -> this.name.equals(object.getName()) && this.serviceName.equals(object.getServiceName()))
				.findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "객체를 찾을 수 없습니다. 목록을 다시 조회하세요."));
		if (Kind.of(selected) != this.operation.kind)
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "선택한 객체 유형에서 지원하지 않는 작업입니다.");

		return switch (this.operation)
		{
			case MAP_GET -> mapValue((IMap<?, ?>) selected, this.data.get("key"));
			case MAP_PUT -> put((IMap<?, ?>) selected, this.data.get("key"), this.data.get("value"));
			case QUEUE_SAMPLE -> queueSample((IQueue<?>) selected);
			case TOPIC_PUBLISH -> publish((ITopic<?>) selected, this.data.get("value"));
		};
	}

	private static MapValue mapValue(IMap<?, ?> map, String key)
	{
		Object value = map.get(key);
		return new MapValue(value != null, value == null ? null : preview(value));
	}

	@SuppressWarnings("unchecked")
	private static Map<String, String> put(IMap<?, ?> map, String key, String value)
	{
		((IMap<String, String>) map).set(key, value);
		return Map.of("message", "값을 저장했습니다.");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, String> publish(ITopic<?> topic, String message)
	{
		((ITopic<String>) topic).publish(message);
		return Map.of("message", "메시지를 발행했습니다.");
	}

	private static QueueSample queueSample(IQueue<?> queue)
	{
		int count = queue.size();
		boolean headOnly = count > MAX_QUEUE_SNAPSHOT;
		List<String> samples = new ArrayList<>(SAMPLE_SIZE);
		if (headOnly)
		{
			Object head = queue.peek();
			if (head != null)
				samples.add(preview(head));
		}
		else if (count > 0)
		{
			// Hazelcast copies the queue locally for iterator(), so use peek() for large queues.
			Iterator<?> items = queue.iterator();
			while (samples.size() < SAMPLE_SIZE && items.hasNext())
				samples.add(preview(items.next()));
		}
		return new QueueSample(count, samples, headOnly);
	}

	private static String preview(Object value)
	{
		if (value instanceof byte[] bytes)
		{
			int length = Math.min(bytes.length, PREVIEW_LENGTH / 2);
			return HexFormat.of().formatHex(bytes, 0, length) + (length < bytes.length ? "…" : "");
		}
		String text = String.valueOf(value);
		return text.length() <= PREVIEW_LENGTH ? text : text.substring(0, PREVIEW_LENGTH) + "…";
	}

	record MapValue(boolean found, String value) { }
	record QueueSample(int count, List<String> samples, boolean headOnly) { }
}
