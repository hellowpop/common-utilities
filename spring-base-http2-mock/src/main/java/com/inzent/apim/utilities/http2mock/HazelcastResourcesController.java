package com.inzent.apim.utilities.http2mock;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Function;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.client.config.ClientConnectionStrategyConfig;
import com.hazelcast.client.config.ClientNetworkConfig;
import com.hazelcast.client.config.RoutingMode;
import com.hazelcast.client.properties.ClientProperty;
import com.hazelcast.core.HazelcastInstance;

@RestController
final class HazelcastResourcesController
{
	private final Semaphore queries = new Semaphore(4);

	@PostMapping(value = "/test/server-resources/hazelcast", consumes = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<?> list(@RequestBody Connection connection, HttpServletRequest request)
	{
		return this.withClient(request, connection::toConfig, HazelcastResourcesController::objects);
	}

	@PostMapping(value = "/test/server-resources/hazelcast/object", consumes = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<?> object(@RequestBody HazelcastObjectRequest action, HttpServletRequest request)
	{
		return this.withClient(request, action::toConfig, action::execute);
	}

	private ResponseEntity<?> withClient(HttpServletRequest request, Supplier<ClientConfig> configuration, Function<HazelcastInstance, ?> action)
	{
		if (!ConsoleRequestOrigin.isSameOrigin(request))
			return error(403, "다른 출처에서는 Hazelcast에 연결할 수 없습니다.");
		ClientConfig config;
		try
		{
			config = configuration.get();
		}
		catch (IllegalArgumentException invalid)
		{
			return error(400, invalid.getMessage());
		}
		if (!this.queries.tryAcquire())
			return error(429, "조회 요청이 많습니다. 잠시 후 다시 연결하세요.");

		try
		{
			HazelcastInstance client = HazelcastClient.newHazelcastClient(config);
			try
			{
				return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(action.apply(client));
			}
			finally
			{
				client.shutdown();
			}
		}
		catch (ResponseStatusException failure)
		{
			return error(failure.getStatusCode().value(), failure.getReason());
		}
		catch (RuntimeException failure)
		{
			return error(502, "Hazelcast 연결 또는 객체 작업에 실패했습니다. 멤버 주소, 클러스터 이름과 객체 상태를 확인하세요.");
		}
		finally
		{
			this.queries.release();
		}
	}

	private static List<ObjectRow> objects(HazelcastInstance client)
	{
		return client.getDistributedObjects().stream()
				.map(object -> new ObjectRow(object.getName(), object.getServiceName(), HazelcastObjectRequest.Kind.of(object)))
				.sorted(Comparator.comparing(ObjectRow::name).thenComparing(ObjectRow::serviceName))
				.toList();
	}

	private static ResponseEntity<Map<String, String>> error(int status, String message)
	{
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("message", message));
	}

	record ObjectRow(String name, String serviceName, HazelcastObjectRequest.Kind kind) { }

	record Connection(String clusterName, List<String> addresses, int connectTimeoutSeconds)
	{
		ClientConfig toConfig()
		{
			if (this.clusterName == null || this.clusterName.isBlank() || this.clusterName.length() > 128 || this.clusterName.chars().anyMatch(Character::isISOControl))
				throw new IllegalArgumentException("클러스터 이름을 1~128자로 입력하세요.");
			if (this.addresses == null || this.addresses.isEmpty() || this.addresses.size() > 8)
				throw new IllegalArgumentException("멤버 주소를 1~8개 입력하세요.");
			if (this.connectTimeoutSeconds < 1 || this.connectTimeoutSeconds > 15)
				throw new IllegalArgumentException("연결 제한시간은 1~15초로 입력하세요.");

			int timeoutMillis = this.connectTimeoutSeconds * 1000;
			ClientConfig config = new ClientConfig().setClusterName(this.clusterName.strip());
			config.setProperty(ClientProperty.INVOCATION_TIMEOUT_SECONDS.getName(), "5");
			ClientNetworkConfig network = config.getNetworkConfig();
			network.setAddresses(this.addresses.stream().map(Connection::memberAddress).distinct().toList());
			network.setConnectionTimeout(Math.min(timeoutMillis, 2000));
			network.getAutoDetectionConfig().setEnabled(false);
			network.getClusterRoutingConfig().setRoutingMode(RoutingMode.SINGLE_MEMBER);
			ClientConnectionStrategyConfig strategy = config.getConnectionStrategyConfig();
			strategy.setAsyncStart(false).setReconnectMode(ClientConnectionStrategyConfig.ReconnectMode.OFF);
			strategy.getConnectionRetryConfig().setClusterConnectTimeoutMillis(timeoutMillis);
			return config;
		}

		private static String memberAddress(String input)
		{
			if (input != null && input.length() <= 260)
			{
				String address = input.strip();
				try
				{
					URI uri = URI.create("tcp://" + address);
					if (uri.getHost() != null && uri.getPort() >= 1 && uri.getPort() <= 65535 && uri.getUserInfo() == null
							&& uri.getRawPath().isEmpty() && uri.getRawQuery() == null && uri.getRawFragment() == null)
						return address;
				}
				catch (IllegalArgumentException invalid)
				{
					// Return the same validation message for invalid URI syntax.
				}
			}
			throw new IllegalArgumentException("멤버 주소를 host:port 또는 [IPv6]:port 형식으로 입력하세요.");
		}
	}
}
