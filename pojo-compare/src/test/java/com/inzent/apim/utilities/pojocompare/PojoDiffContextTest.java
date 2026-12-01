package com.inzent.apim.utilities.pojocompare;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;

class PojoDiffContextTest {
	@Test
	void findsChangedInheritedAndNestedFields() throws Exception {
		Model source = new Model(1, "same", new Child("before"), new int[]{1});
		Model target = new Model(2, "same", new Child("after"), new int[]{1});
		PojoDiffContext<Model> context = new PojoDiffContext<>(source, target);

		List<String> names = new ArrayList<>();
		context.iterateDiffs(field -> names.add(field.getField().getName()));
		Assertions.assertEquals(List.of("child", "count"), names);
		Assertions.assertTrue(context.getDiff("label").isEmpty());
		Assertions.assertTrue(context.getDiff("numbers").isEmpty());
		Assertions.assertTrue(context.getDiff("missing").isEmpty());
		PojoDiffField inherited = context.getDiff(Parent.class.getDeclaredField("count")).orElseThrow();
		Assertions.assertEquals(1, inherited.getSourceValue());
		Assertions.assertEquals(2, inherited.getTargetValue());
		PojoDiffField child = context.getDiff("child").orElseThrow();
		Assertions.assertSame(context, child.getContext());
		CompareResult result = child.getCompareResult();
		Assertions.assertEquals(CompareResult.DIFFERENT, result);
		PojoDiffContext<?> nested = child.getChildContext().orElseThrow();
		Assertions.assertSame(context, nested.getParentContext().orElseThrow());
		Assertions.assertSame(source.child, nested.getSource());
		Assertions.assertEquals("after", nested.getDiff("value").orElseThrow().getTargetValue());
	}

	@Test
	void previewCopiesStateAndMergeChangesOriginal() {
		Model source = new Model(1, "before", new Child("old"), new int[]{1, 2});
		Model target = new Model(2, null, new Child("new"), new int[]{3, 4});
		PojoDiffContext<Model> context = new PojoDiffContext<>(source, target);

		Model preview = context.preflight();
		Assertions.assertNotSame(source, preview);
		Assertions.assertNotSame(target.child, preview.child);
		Assertions.assertNotSame(target.numbers, preview.numbers);
		Assertions.assertEquals("old", source.child.value);
		Assertions.assertNotSame(preview, context.preflight());
		Assertions.assertSame(source, context.merge());
		Assertions.assertEquals(((Parent) preview).count, ((Parent) source).count);
		Assertions.assertNull(source.label);
		Assertions.assertEquals(preview.child.value, source.child.value);
		Assertions.assertArrayEquals(preview.numbers, source.numbers);
		Assertions.assertNotSame(target.child, source.child);
	}

	@Test
	void copiesUnchangedPreviewAndKeepsUnchangedMergeReference() {
		Model source = new Model(1, "old", new Child("same"), new int[]{1});
		Model target = new Model(1, "new", new Child("same"), new int[]{1});
		Child originalChild = source.child;
		PojoDiffContext<Model> context = new PojoDiffContext<>(source, target);

		Assertions.assertNotSame(originalChild, context.preflight().child);
		context.merge();
		Assertions.assertSame(originalChild, source.child);
	}

	@Test
	void handlesNullBeanReplacements() {
		Model source = new Model(1, null, null, null);
		Model target = new Model(1, null, new Child("added"), null);
		PojoDiffContext<Model> addition = new PojoDiffContext<>(source, target);
		Assertions.assertEquals("added", addition.preflight().child.value);
		Assertions.assertNotSame(target.child, addition.merge().child);

		PojoDiffContext<Model> removal = new PojoDiffContext<>(source, new Model());
		Assertions.assertNull(removal.preflight().child);
		Assertions.assertNull(removal.merge().child);
	}

	@Test
	void excludesTransientFieldsFromComparisonAndApplication() throws Exception {
		Model source = new Model(1, "same", new Child("before"), null);
		Model target = new Model(1, "same", new Child("after"), null);
		((Parent) source).runtimeState = "source root";
		((Parent) target).runtimeState = "target root";
		source.child.runtimeState = "source child";
		target.child.runtimeState = "target child";
		PojoDiffContext<Model> context = new PojoDiffContext<>(source, target);

		Assertions.assertTrue(context.getDiff("runtimeState").isEmpty());
		Assertions.assertTrue(context.getDiff(Parent.class.getDeclaredField("runtimeState")).isEmpty());
		PojoDiffContext<?> nested = context.getDiff("child").orElseThrow().getChildContext().orElseThrow();
		Assertions.assertTrue(nested.getDiff("runtimeState").isEmpty());
		Assertions.assertFalse(context.toJson().contains("runtimeState"));
		Assertions.assertFalse(context.toXml().contains("runtimeState"));
		Model preview = context.preflight();
		Assertions.assertNull(((Parent) preview).runtimeState);
		Assertions.assertNull(preview.child.runtimeState);
		Assertions.assertEquals("after", context.merge().child.value);
		Assertions.assertEquals("source root", ((Parent) source).runtimeState);
		Assertions.assertNull(source.child.runtimeState);
	}

	@Test
	void excludesTransientFieldsWhenCopyingAnAddedBean() {
		Model source = new Model();
		Model target = new Model(0, null, new Child("added"), null);
		target.child.runtimeState = "target child";

		PojoDiffContext<Model> context = new PojoDiffContext<>(source, target);
		Assertions.assertNull(context.preflight().child.runtimeState);
		Assertions.assertNull(context.merge().child.runtimeState);
	}

	@Test
	void usesCollectionEqualityAcrossImplementations() {
		Values source = new Values();
		Values target = new Values();
		source.items = new ArrayList<>(List.of("item"));
		target.items = List.of("item");

		Assertions.assertTrue(new PojoDiffContext<>(source, target).getDiff("items").isEmpty());
	}

	@Test
	void copiedArrayRetainsElementEqualityAndSupportsArrayCycles() {
		Values source = new Values();
		Values target = new Values();
		source.elements = new Object[]{null, null};
		target.elements = new Object[]{new Child("entry"), null};
		target.elements[1] = target.elements;

		PojoDiffContext<Values> context = new PojoDiffContext<>(source, target);
		Values preview = context.preflight();
		Assertions.assertNotSame(target.elements, preview.elements);
		Assertions.assertSame(preview.elements, preview.elements[1]);
		Assertions.assertTrue(new PojoDiffContext<>(preview, target).getDiff("elements").isEmpty());
	}

	@Test
	void exposedFieldDoesNotControlContextAccess() {
		Model source = new Model(1, "old", null, null);
		Model target = new Model(1, "new", null, null);
		PojoDiffContext<Model> context = new PojoDiffContext<>(source, target);

		context.getDiff("label").orElseThrow().getField().setAccessible(false);
		Assertions.assertEquals("new", context.merge().label);
	}

	@Test
	void resolvesHiddenFieldsByDeclaration() throws Exception {
		Shadow source = new Shadow(1);
		Shadow target = new Shadow(2);
		PojoDiffContext<Shadow> context = new PojoDiffContext<>(source, target);

		Assertions.assertTrue(context.getDiff("count").isEmpty());
		Assertions.assertEquals(2, context.getDiff(Parent.class.getDeclaredField("count")).orElseThrow().getTargetValue());
	}

	@Test
	void mergePreparesAllChangesBeforeWritingOriginal() {
		WithLockedField source = new WithLockedField(1);
		WithLockedField target = new WithLockedField(2);
		target.changed = "target";
		PojoDiffContext<WithLockedField> context = new PojoDiffContext<>(source, target);

		Assertions.assertThrows(IllegalArgumentException.class, context::merge);
		Assertions.assertEquals("source", source.changed);
	}

	@Test
	void rejectsRecursiveBeanPathsAndMismatchedRootTypes() {
		Child recursive = new Child("cycle");
		recursive.next = recursive;
		Assertions.assertThrows(IllegalArgumentException.class, () -> new PojoDiffContext<>(recursive, recursive));
		Assertions.assertThrows(IllegalArgumentException.class, () -> new PojoDiffContext<>(new Model(), new Child("other")));
	}

	@Test
	void refusesToApplyOneSidedBeanCycle() {
		Child source = new Child("original");
		Child target = new Child("target");
		target.next = target;
		PojoDiffContext<Child> context = new PojoDiffContext<>(source, target);

		Assertions.assertThrows(IllegalArgumentException.class, context::preflight);
		Assertions.assertThrows(IllegalArgumentException.class, context::merge);
		Assertions.assertNull(source.next);
		Assertions.assertEquals("original", source.value);
	}

	@Test
	void xmlCanRepresentArbitraryMapKeysAndNestedArrays() throws Exception {
		Values source = new Values();
		Values target = new Values();
		target.elements = new Object[]{Map.of("key with space", "value"), new int[][]{{1}, {2, 3}}};
		PojoDiffContext<Values> context = new PojoDiffContext<>(source, target);

		ObjectMapper jsonMapper = new ObjectMapper();
		JsonNode json = jsonMapper.readTree(context.toJson()).path("fields").get(0).path("targetValue");
		JsonNode xml = new XmlMapper().readTree(context.toXml());
		Assertions.assertEquals("json", xml.path("valueEncoding").asText());
		Assertions.assertEquals(json, jsonMapper.readTree(xml.path("fields").path("field").path("targetValue").asText()));
	}

	@Test
	void exportsOnlyChangedFieldsToJsonAndXml() throws Exception {
		Model source = new Model(1, "before", new Child("old"), new int[]{1});
		Model target = new Model(1, null, new Child("new & <value>"), new int[]{1});
		PojoDiffContext<Model> context = new PojoDiffContext<>(source, target);

		JsonNode json = new ObjectMapper().readTree(context.toJson());
		Assertions.assertEquals(2, json.path("fields").size());
		JsonNode child = json.path("fields").get(0);
		Assertions.assertEquals("child", child.path("name").asText());
		Assertions.assertEquals("new & <value>", child.path("fields").get(0).path("targetValue").asText());
		Assertions.assertTrue(json.path("fields").get(1).path("targetValue").isNull());

		String xml = context.toXml();
		Assertions.assertTrue(xml.startsWith("<diff"));
		Assertions.assertTrue(xml.contains(System.lineSeparator()) || xml.contains("\n"));
		JsonNode xmlTree = new XmlMapper().readTree(xml);
		Assertions.assertEquals("new & <value>", new ObjectMapper().readTree(xmlTree.path("fields").path("field").get(0).path("fields").path("field").path("targetValue").asText()).asText());
		Assertions.assertTrue(xml.contains("xsi:nil=\"true\""));
	}

	private static class Parent {
		private int count;
		private transient String runtimeState;

		private Parent() {
		}

		private Parent(int count) {
			this.count = count;
		}
	}

	private static class Model extends Parent {
		private Child child;
		private String label;
		private int[] numbers;

		private Model() {
		}

		private Model(int count, String label, Child child, int[] numbers) {
			super(count);
			this.label = label;
			this.child = child;
			this.numbers = numbers;
		}
	}

	private static class Shadow extends Parent {
		private int count = 9;

		private Shadow(int count) {
			super(count);
		}
	}

	private static class Child {
		private Child next;
		private transient String runtimeState;
		private String value;

		private Child() {
		}

		private Child(String value) {
			this.value = value;
		}
	}

	private static class WithLockedField {
		private String changed = "source";
		private final int locked;

		private WithLockedField(int locked) {
			this.locked = locked;
		}
	}

	private static class Values {
		private Object[] elements;
		private List<String> items;
	}
}
