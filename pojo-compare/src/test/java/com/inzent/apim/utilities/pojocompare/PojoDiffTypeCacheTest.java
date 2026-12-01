package com.inzent.apim.utilities.pojocompare;

import java.time.LocalDate;
import java.time.temporal.TemporalAccessor;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.inzent.apim.utilities.pojocompare.PojoDiffConfiguration.FieldKind;

class PojoDiffTypeCacheTest {
	@Test
	void reusesDetectedTypesAcrossContextsAndAfterClearDetectsAgain() {
		AtomicInteger detections = new AtomicInteger();
		PojoDiffConfiguration configuration = PojoDiffConfiguration.builder().singleValueType(type -> {
			if (type == UUID.class) {
				detections.incrementAndGet();
				return true;
			}
			return false;
		}).build();
		Model source = new Model();
		Model target = new Model();
		target.value = UUID.fromString("6b03c052-780f-4862-8500-75b3dde4a8ef");

		PojoDiffContext<Model> first = new PojoDiffContext<>(source, target, configuration);
		PojoDiffContext<Model> second = new PojoDiffContext<>(source, target, configuration);
		Assertions.assertSame(target.value, first.preflight().value);
		Assertions.assertSame(target.value, second.merge().value);
		Assertions.assertEquals(1, detections.get());
		Assertions.assertEquals(2, configuration.getCachedTypeCount());

		configuration.clearCache();
		Assertions.assertEquals(0, configuration.getCachedTypeCount());
		new PojoDiffContext<>(source, target, configuration);
		Assertions.assertEquals(2, detections.get());
	}

	@Test
	void evictsTheLeastRecentlyUsedTypeAtTheLimit() {
		Map<Class<?>, Integer> calls = new HashMap<>();
		PojoDiffConfiguration configuration = PojoDiffConfiguration.builder().maximumCacheSize(2).singleValueType(type -> {
			calls.merge(type, 1, Integer::sum);
			return false;
		}).build();

		configuration.kind(String.class, String.class);
		configuration.kind(Integer.class, Integer.class);
		configuration.kind(String.class, String.class);
		configuration.kind(Long.class, Long.class);
		Assertions.assertEquals(2, configuration.getCachedTypeCount());
		configuration.kind(String.class, String.class);
		configuration.kind(Integer.class, Integer.class);
		Assertions.assertEquals(Map.of(String.class, 1, Integer.class, 2, Long.class, 1), calls);
		Assertions.assertEquals(2, configuration.getCachedTypeCount());
	}

	@Test
	void appliesExactRegistrationsThenPredicatesInRegistrationOrder() {
		PojoDiffConfiguration configuration = PojoDiffConfiguration.builder()
				.singleValueType(TemporalAccessor.class)
				.containerType(Date.class::isAssignableFrom)
				.structureType(TemporalAccessor.class::isAssignableFrom)
				.singleValueType(type -> true)
				.build();

		Assertions.assertEquals(FieldKind.STRUCTURE, configuration.kind(Object.class, LocalDate.class));
		Assertions.assertEquals(FieldKind.SINGLE_VALUE, configuration.kind(TemporalAccessor.class, LocalDate.class));
		Assertions.assertEquals(FieldKind.CONTAINER, configuration.kind(Object.class, Date.class));
		Assertions.assertEquals(FieldKind.SINGLE_VALUE, configuration.kind(Object.class, UUID.class));
		Assertions.assertEquals(FieldKind.CONTAINER, configuration.kind(Object.class, int[].class));
	}

	@Test
	void acceptsZeroAsDisabledAndRejectsNegativeCapacity() {
		AtomicInteger calls = new AtomicInteger();
		PojoDiffConfiguration configuration = PojoDiffConfiguration.builder().maximumCacheSize(0).singleValueType(type -> {
			calls.incrementAndGet();
			return true;
		}).build();

		configuration.kind(String.class, String.class);
		configuration.kind(String.class, String.class);
		Assertions.assertEquals(2, calls.get());
		Assertions.assertEquals(0, configuration.getCachedTypeCount());
		Assertions.assertThrows(IllegalArgumentException.class, () -> PojoDiffConfiguration.builder().maximumCacheSize(-1).build());
	}

	@Test
	void clearDiscardsCacheWritesFromEarlierDetections() throws Exception {
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch resume = new CountDownLatch(1);
		PojoDiffConfiguration configuration = PojoDiffConfiguration.builder().singleValueType(type -> {
			entered.countDown();
			try {
				Assertions.assertTrue(resume.await(10, TimeUnit.SECONDS));
			}
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new AssertionError(exception);
			}
			return true;
		}).build();
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<FieldKind> lookup = executor.submit(() -> configuration.kind(Object.class, UUID.class));
			Assertions.assertTrue(entered.await(10, TimeUnit.SECONDS));
			executor.submit(configuration::clearCache).get(10, TimeUnit.SECONDS);
			resume.countDown();
			Assertions.assertEquals(FieldKind.SINGLE_VALUE, lookup.get(10, TimeUnit.SECONDS));
			Assertions.assertEquals(0, configuration.getCachedTypeCount());
			Assertions.assertEquals(FieldKind.SINGLE_VALUE, configuration.kind(Object.class, UUID.class));
			Assertions.assertEquals(1, configuration.getCachedTypeCount());
		}
		finally {
			resume.countDown();
			executor.shutdownNow();
		}
	}

	private static class Model {
		private Object value;
	}
}
