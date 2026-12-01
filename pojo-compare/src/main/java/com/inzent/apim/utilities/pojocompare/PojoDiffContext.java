package com.inzent.apim.utilities.pojocompare;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.inzent.apim.utilities.pojocompare.PojoDiffConfiguration.FieldKind;

import lombok.Getter;

/** Captures the field differences between two instances of the same POJO class. */
public final class PojoDiffContext<T> {
	@Getter
	private final T source;
	@Getter
	private final T target;
	private final PojoDiffContext<?> parentContext;
	private final PojoDiffConfiguration configuration;
	private final List<PojoDiffField> fields;
	private final List<PojoDiffField> diffs;

	public PojoDiffContext(T source, T target) {
		this(source, target, PojoDiffConfiguration.defaults());
	}

	public PojoDiffContext(T source, T target, PojoDiffConfiguration configuration) {
		this(source, target, Objects.requireNonNull(configuration, "configuration"), null, Collections.newSetFromMap(new IdentityHashMap<>()), Collections.newSetFromMap(new IdentityHashMap<>()));
	}

	private PojoDiffContext(T source, T target, PojoDiffConfiguration configuration, PojoDiffContext<?> parentContext, Set<Object> sourcePath, Set<Object> targetPath) {
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(target, "target");
		Class<?> type = source.getClass();
		if (type != target.getClass() || (parentContext == null && configuration.kind(type, type) != FieldKind.STRUCTURE)) {
			throw new IllegalArgumentException("Expected two POJOs of the same runtime class: " + type.getName() + " and " + target.getClass().getName());
		}
		if (sourcePath.contains(source) || targetPath.contains(target)) {
			throw new IllegalArgumentException("Cyclic POJO path at " + type.getName());
		}
		this.source = source;
		this.target = target;
		this.configuration = configuration;
		this.parentContext = parentContext;
		sourcePath.add(source);
		targetPath.add(target);
		try {
			List<PojoDiffField> compared = new ArrayList<>();
			for (Field field : PojoFields.fields(type)) {
				Object before = PojoFields.read(field, source);
				Object after = PojoFields.read(field, target);
				FieldKind beforeKind = before == null ? null : configuration.kind(field.getType(), before.getClass());
				FieldKind afterKind = after == null ? null : configuration.kind(field.getType(), after.getClass());
				PojoDiffContext<?> child = null;
				boolean changed;
				if (beforeKind == FieldKind.STRUCTURE && afterKind == FieldKind.STRUCTURE && before.getClass() == after.getClass()) {
					child = new PojoDiffContext<>(before, after, configuration, this, sourcePath, targetPath);
					changed = !child.diffs.isEmpty();
				}
				else if (beforeKind != afterKind || beforeKind == FieldKind.STRUCTURE) {
					changed = true;
				}
				else if (beforeKind == FieldKind.CONTAINER) {
					changed = !PojoFields.containersEqual(before, after);
				}
				else {
					changed = !Objects.equals(before, after);
				}
				compared.add(new PojoDiffField(this, field, before, after, child, changed ? CompareResult.DIFFERENT : CompareResult.EQUAL));
			}
			this.fields = List.copyOf(compared);
			this.diffs = compared.stream().filter(PojoDiffField::isDifferent).toList();
		}
		finally {
			sourcePath.remove(source);
			targetPath.remove(target);
		}
	}

	public Optional<PojoDiffContext<?>> getParentContext() {
		return Optional.ofNullable(this.parentContext);
	}

	/** Resolves a name against the nearest declaring class. */
	public Optional<PojoDiffField> getDiff(String name) {
		Objects.requireNonNull(name, "name");
		return this.fields.stream().filter(diff -> diff.declaration().getName().equals(name)).findFirst().filter(PojoDiffField::isDifferent);
	}

	/** Resolves a specific field declaration, including a hidden inherited field. */
	public Optional<PojoDiffField> getDiff(Field field) {
		Objects.requireNonNull(field, "field");
		return this.diffs.stream().filter(diff -> diff.declaration().equals(field)).findFirst();
	}

	/** Visits changed fields at this level. */
	public void iterateDiffs(Consumer<PojoDiffField> consumer) {
		this.diffs.forEach(consumer);
	}

	List<PojoDiffField> differences() {
		return this.diffs;
	}

	/** Builds a new result from the captured field values. */
	public T preflight() {
		@SuppressWarnings("unchecked")
		Class<? extends T> type = (Class<? extends T>) this.source.getClass();
		T result = PojoFields.instantiate(type);
		for (PojoDiffField field : this.fields) {
			PojoFields.requireWritable(field.declaration());
			PojoFields.write(field.declaration(), result, this.resultValue(field));
		}
		return result;
	}

	/** Prepares replacement values and applies this level's changes to its source. */
	public T merge() {
		List<Object> replacements = new ArrayList<>(this.diffs.size());
		for (PojoDiffField diff : this.diffs) {
			PojoFields.requireWritable(diff.declaration());
			replacements.add(this.resultValue(diff));
		}
		for (int index = 0; index < this.diffs.size(); index++) {
			PojoFields.write(this.diffs.get(index).declaration(), this.source, replacements.get(index));
		}
		return this.source;
	}

	private Object resultValue(PojoDiffField field) {
		PojoDiffContext<?> child = field.getChildContext().orElse(null);
		if (child != null) {
			return child.preflight();
		}
		return PojoFields.copyValue(field.declaration().getType(), field.isDifferent() ? field.getTargetValue() : field.getSourceValue(), this.configuration);
	}

	public String toJson() throws JsonProcessingException {
		return PojoDiffExport.toJson(this);
	}

	public String toXml() throws JsonProcessingException {
		return PojoDiffExport.toXml(this);
	}
}
