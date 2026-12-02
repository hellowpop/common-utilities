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
	private final List<FieldState> fields;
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
			List<FieldState> compared = new ArrayList<>();
			List<PojoDiffField> changes = new ArrayList<>();
			for (Field field : PojoFields.fields(type)) {
				Object before = PojoFields.read(field, source);
				Object after = PojoFields.read(field, target);
				if (after == null) {
					compared.add(new FieldState(field, before, null, true));
					continue;
				}
				FieldKind beforeKind = before == null ? null : configuration.kind(field.getType(), before.getClass());
				FieldKind afterKind = configuration.kind(field.getType(), after.getClass());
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
				compared.add(new FieldState(field, changed ? after : before, child, false));
				if (changed) {
					changes.add(new PojoDiffField(this, field, before, after, child, CompareResult.DIFFERENT));
				}
			}
			this.fields = List.copyOf(compared);
			this.diffs = List.copyOf(changes);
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
		return this.fields.stream().map(FieldState::declaration).filter(field -> field.getName().equals(name)).findFirst().flatMap(this::getDiff);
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

	/** Returns a new instance populated with the captured changes. */
	public T preflight() {
		T result = this.newInstance();
		for (PojoDiffField diff : this.diffs) {
			Field field = diff.declaration();
			PojoFields.requireWritable(field);
			PojoDiffContext<?> child = diff.getChildContext().orElse(null);
			Object value = child == null ? this.copyValue(field, diff.getTargetValue()) : child.preflight();
			PojoFields.write(field, result, value);
		}
		return result;
	}

	/** Applies changes to the source and returns a separate instance populated with those changes. */
	public T merge() {
		T result = this.preflight();
		List<Object> replacements = new ArrayList<>(this.diffs.size());
		for (PojoDiffField diff : this.diffs) {
			PojoDiffContext<?> child = diff.getChildContext().orElse(null);
			replacements.add(this.mergedValue(diff.declaration(), diff.getTargetValue(), child));
		}
		for (int index = 0; index < this.diffs.size(); index++) {
			PojoFields.write(this.diffs.get(index).declaration(), this.source, replacements.get(index));
		}
		return result;
	}

	private T mergedCopy() {
		T result = this.newInstance();
		for (FieldState state : this.fields) {
			Field field = state.declaration();
			PojoFields.requireWritable(field);
			Object value = state.retainSourceValue() ? state.value() : this.mergedValue(field, state.value(), state.child());
			PojoFields.write(field, result, value);
		}
		return result;
	}

	private Object mergedValue(Field field, Object value, PojoDiffContext<?> child) {
		return child == null ? this.copyValue(field, value) : child.mergedCopy();
	}

	private Object copyValue(Field field, Object value) {
		return PojoFields.copyValue(field.getType(), value, this.configuration);
	}

	private T newInstance() {
		@SuppressWarnings("unchecked")
		Class<? extends T> type = (Class<? extends T>) this.source.getClass();
		return PojoFields.instantiate(type);
	}

	private record FieldState(Field declaration, Object value, PojoDiffContext<?> child, boolean retainSourceValue) {
	}

	public String toJson() throws JsonProcessingException {
		return PojoDiffExport.toJson(this);
	}

	public String toXml() throws JsonProcessingException {
		return PojoDiffExport.toXml(this);
	}
}
