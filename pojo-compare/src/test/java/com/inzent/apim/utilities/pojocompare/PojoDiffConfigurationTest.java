package com.inzent.apim.utilities.pojocompare;

import java.time.LocalDate;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;

class PojoDiffConfigurationTest {
	@Test
	void comparesPrimitiveBoxedAndDateValuesWithoutChildContexts() throws Exception {
		Values source = new Values();
		Values target = new Values();
		source.date = LocalDate.of(2026, 12, 1);
		target.date = source.date.plusDays(1);
		source.number = 1;
		target.number = 2;
		source.boxed = 1;
		target.boxed = 2;
		PojoDiffContext<Values> context = new PojoDiffContext<>(source, target);

		for (String name : Set.of("number", "boxed", "date")) {
			Assertions.assertTrue(context.getDiff(name).orElseThrow().getChildContext().isEmpty());
		}
		Assertions.assertEquals(target.date, context.preflight().date);
		Assertions.assertEquals(target.date, context.merge().date);
		ObjectMapper json = new ObjectMapper();
		Assertions.assertEquals("2026-12-02", json.readTree(context.toJson()).path("fields").get(1).path("targetValue").asText());
		JsonNode xml = new XmlMapper().readTree(context.toXml());
		Assertions.assertEquals("2026-12-02", json.readTree(xml.path("fields").path("field").get(1).path("targetValue").asText()).asText());
	}

	@Test
	void allowsAnExplicitSingleValueAndUsesItDuringReplacementCopy() {
		Values source = new Values();
		Values target = new Values();
		target.id = UUID.fromString("c9e837a8-e97c-4d92-9233-04c0534f2b40");
		target.nested = new Nested();
		target.nested.token = new Token("value");
		Assertions.assertThrows(IllegalArgumentException.class, () -> new PojoDiffContext<>(source, target));

		PojoDiffConfiguration configuration = new PojoDiffConfiguration(Set.of(UUID.class, Token.class), Set.of());
		PojoDiffContext<Values> context = new PojoDiffContext<>(source, target, configuration);
		Assertions.assertTrue(context.getDiff("id").orElseThrow().getChildContext().isEmpty());
		Values preview = context.preflight();
		Assertions.assertNotSame(target.nested, preview.nested);
		Assertions.assertSame(target.nested.token, preview.nested.token);
		Assertions.assertSame(target.nested.token, context.merge().nested.token);
	}

	@Test
	void declaredStructureOverridesRuntimeSingleValueInNestedContexts() {
		Values source = new Values();
		Values target = new Values();
		source.nested = new Nested();
		target.nested = new Nested();
		source.nested.time = new MutableTime(1);
		target.nested.time = new MutableTime(2);
		PojoDiffContext<Values> defaults = new PojoDiffContext<>(source, target);
		PojoDiffContext<?> defaultNested = defaults.getDiff("nested").orElseThrow().getChildContext().orElseThrow();
		Assertions.assertTrue(defaultNested.getDiff("time").orElseThrow().getChildContext().isEmpty());

		PojoDiffConfiguration configuration = new PojoDiffConfiguration(Set.of(MutableTime.class), Set.of(TemporalAccessor.class));
		PojoDiffContext<Values> context = new PojoDiffContext<>(source, target, configuration);
		PojoDiffContext<?> nested = context.getDiff("nested").orElseThrow().getChildContext().orElseThrow();
		PojoDiffContext<?> time = nested.getDiff("time").orElseThrow().getChildContext().orElseThrow();
		Assertions.assertEquals(2, time.getDiff("unit").orElseThrow().getTargetValue());
		Values preview = context.preflight();
		Assertions.assertNotSame(target.nested.time, preview.nested.time);
		Assertions.assertEquals(2, ((MutableTime) context.merge().nested.time).unit);
	}

	@Test
	void exportsAnAddedTemporalStructureAsItsFields() throws Exception {
		Nested source = new Nested();
		Nested target = new Nested();
		target.time = new MutableTime(42);
		PojoDiffConfiguration configuration = new PojoDiffConfiguration(Set.of(), Set.of(TemporalAccessor.class));
		PojoDiffContext<Nested> context = new PojoDiffContext<>(source, target, configuration);

		ObjectMapper json = new ObjectMapper();
		Assertions.assertEquals(42, json.readTree(context.toJson()).path("fields").get(0).path("targetValue").path("unit").asInt());
		JsonNode xml = new XmlMapper().readTree(context.toXml());
		Assertions.assertEquals(42, json.readTree(xml.path("fields").path("field").path("targetValue").asText()).path("unit").asInt());
	}

	@Test
	void rejectsConflictingTypeRegistrations() {
		Assertions.assertThrows(IllegalArgumentException.class, () -> new PojoDiffConfiguration(Set.of(Token.class), Set.of(Token.class)));
	}

	@Test
	void rejectsArrayTypeRegistrations() {
		Assertions.assertThrows(IllegalArgumentException.class, () -> new PojoDiffConfiguration(Set.of(int[].class), Set.of()));
		Assertions.assertThrows(IllegalArgumentException.class, () -> new PojoDiffConfiguration(Set.of(), Set.of(String[][].class)));
	}

	@Test
	void comparesAndCopiesArraysWithDeclaredTypeOverrides() {
		ArrayValue source = new ArrayValue();
		ArrayValue target = new ArrayValue();
		source.value = new int[]{1};
		for (PojoDiffConfiguration config : Set.of(new PojoDiffConfiguration(Set.of(Object.class), Set.of()), new PojoDiffConfiguration(Set.of(), Set.of(Object.class)))) {
			target.value = new int[]{1};
			PojoDiffContext<ArrayValue> context = new PojoDiffContext<>(source, target, config);
			Assertions.assertTrue(context.getDiff("value").isEmpty());
			Assertions.assertNull(context.preflight().value);

			target.value = new int[]{2};
			int[] preview = (int[]) new PojoDiffContext<>(source, target, config).preflight().value;
			Assertions.assertArrayEquals(new int[]{2}, preview);
			Assertions.assertNotSame(target.value, preview);
		}
	}

	private static class ArrayValue {
		private Object value;
	}

	private static class Values {
		private Integer boxed;
		private LocalDate date;
		private UUID id;
		private Nested nested;
		private int number;
	}

	private static class Nested {
		private TemporalAccessor time;
		private Token token;
	}

	private record Token(String value) {
	}

	private static class MutableTime implements TemporalAccessor {
		private int unit;

		private MutableTime() {
		}

		private MutableTime(int unit) {
			this.unit = unit;
		}

		@Override
		public boolean isSupported(TemporalField field) {
			return false;
		}

		@Override
		public long getLong(TemporalField field) {
			return this.unit;
		}
	}
}
