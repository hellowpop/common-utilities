package com.inzent.apim.utilities.pojocompare;

import java.time.ZoneId;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalAmount;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.Predicate;

/** Shareable type rules with a bounded cache of detected runtime types. */
public final class PojoDiffConfiguration {
	enum FieldKind {
		SINGLE_VALUE,
		STRUCTURE,
		CONTAINER
	}

	private static final Set<Class<?>> SINGLE_VALUE_DEFAULTS = Set.of(Boolean.class, Byte.class, Short.class, Integer.class, Long.class, Float.class, Double.class, Character.class, Void.class, String.class);
	private static final int DEFAULT_MAXIMUM_CACHE_SIZE = 256;
	private static final PojoDiffConfiguration DEFAULTS = new PojoDiffConfiguration(Set.of(), Set.of());

	private final Set<Class<?>> singleValueTypes;
	private final Set<Class<?>> structureTypes;
	private final List<TypeRule> rules;
	private final int maximumCacheSize;
	private final Map<Class<?>, FieldKind> detectedTypes = new LinkedHashMap<>(16, 0.75f, true);
	private long cacheGeneration;

	/** Adds exact class overrides to the default type rules. */
	public PojoDiffConfiguration(Set<Class<?>> singleValueTypes, Set<Class<?>> structureTypes) {
		this(singleValueTypes, structureTypes, List.of(), DEFAULT_MAXIMUM_CACHE_SIZE);
	}

	private PojoDiffConfiguration(Set<Class<?>> singleValueTypes, Set<Class<?>> structureTypes, List<TypeRule> rules, int maximumCacheSize) {
		if (maximumCacheSize < 0) {
			throw new IllegalArgumentException("maximumCacheSize must be non-negative");
		}
		this.singleValueTypes = Set.copyOf(singleValueTypes);
		this.structureTypes = Set.copyOf(structureTypes);
		this.rules = List.copyOf(rules);
		this.maximumCacheSize = maximumCacheSize;
		this.singleValueTypes.forEach(PojoDiffConfiguration::requireNonArrayType);
		for (Class<?> type : this.structureTypes) {
			requireNonArrayType(type);
			if (this.singleValueTypes.contains(type)) {
				throw new IllegalArgumentException("Type is registered as both single value and structure: " + type.getTypeName());
			}
			if (type.isPrimitive()) {
				throw new IllegalArgumentException("Type has no POJO field structure: " + type.getTypeName());
			}
		}
	}

	public static PojoDiffConfiguration defaults() {
		return DEFAULTS;
	}

	public static Builder builder() {
		return new Builder();
	}

	/** Clears the shared detection cache for this configuration. */
	public void clearCache() {
		synchronized (this.detectedTypes) {
			this.detectedTypes.clear();
			this.cacheGeneration++;
		}
	}

	public int getCachedTypeCount() {
		synchronized (this.detectedTypes) {
			return this.detectedTypes.size();
		}
	}

	FieldKind kind(Class<?> declaredType, Class<?> runtimeType) {
		if (runtimeType.isArray()) {
			return FieldKind.CONTAINER;
		}
		FieldKind override = this.configuredKind(declaredType);
		if (override == null && runtimeType != declaredType) {
			override = this.configuredKind(runtimeType);
		}
		if (override != null) {
			return override;
		}
		return this.detectedKind(runtimeType);
	}

	private FieldKind detectedKind(Class<?> runtimeType) {
		if (this.maximumCacheSize == 0) {
			return this.detectKind(runtimeType);
		}
		long generation;
		synchronized (this.detectedTypes) {
			FieldKind cached = this.detectedTypes.get(runtimeType);
			if (cached != null) {
				return cached;
			}
			generation = this.cacheGeneration;
		}

		// Predicates run without holding the cache lock.
		FieldKind detected = this.detectKind(runtimeType);
		synchronized (this.detectedTypes) {
			if (generation != this.cacheGeneration) {
				return detected;
			}
			FieldKind cached = this.detectedTypes.get(runtimeType);
			if (cached != null) {
				return cached;
			}
			if (this.detectedTypes.size() == this.maximumCacheSize) {
				Iterator<Class<?>> oldestFirst = this.detectedTypes.keySet().iterator();
				oldestFirst.next();
				oldestFirst.remove();
			}
			this.detectedTypes.put(runtimeType, detected);
			return detected;
		}
	}

	private FieldKind detectKind(Class<?> runtimeType) {
		for (TypeRule rule : this.rules) {
			if (rule.predicate().test(runtimeType)) {
				return rule.kind();
			}
		}
		if (Collection.class.isAssignableFrom(runtimeType) || Map.class.isAssignableFrom(runtimeType)) {
			return FieldKind.CONTAINER;
		}
		if (SINGLE_VALUE_DEFAULTS.contains(runtimeType) || Enum.class.isAssignableFrom(runtimeType)
				|| Date.class.isAssignableFrom(runtimeType) || Calendar.class.isAssignableFrom(runtimeType) || TimeZone.class.isAssignableFrom(runtimeType)
				|| TemporalAccessor.class.isAssignableFrom(runtimeType) || TemporalAmount.class.isAssignableFrom(runtimeType) || ZoneId.class.isAssignableFrom(runtimeType)) {
			return FieldKind.SINGLE_VALUE;
		}
		String module = runtimeType.getModule().getName();
		if (module != null && (module.startsWith("java.") || module.startsWith("jdk."))) {
			throw new IllegalArgumentException("Register JDK type in PojoDiffConfiguration: " + runtimeType.getTypeName());
		}
		return FieldKind.STRUCTURE;
	}

	private static void requireNonArrayType(Class<?> type) {
		if (type.isArray()) {
			throw new IllegalArgumentException("Array types are handled as containers and cannot be registered: " + type.getTypeName());
		}
	}

	private FieldKind configuredKind(Class<?> type) {
		if (this.singleValueTypes.contains(type)) {
			return FieldKind.SINGLE_VALUE;
		}
		if (this.structureTypes.contains(type)) {
			return FieldKind.STRUCTURE;
		}
		return null;
	}

	private record TypeRule(Predicate<Class<?>> predicate, FieldKind kind) {
	}

	public static final class Builder {
		private final Set<Class<?>> singleValueTypes = new HashSet<>();
		private final Set<Class<?>> structureTypes = new HashSet<>();
		private final List<TypeRule> rules = new ArrayList<>();
		private int maximumCacheSize = DEFAULT_MAXIMUM_CACHE_SIZE;

		private Builder() {
		}

		public Builder singleValueType(Class<?> type) {
			this.singleValueTypes.add(Objects.requireNonNull(type, "type"));
			return this;
		}

		public Builder structureType(Class<?> type) {
			this.structureTypes.add(Objects.requireNonNull(type, "type"));
			return this;
		}

		public Builder singleValueType(Predicate<Class<?>> predicate) {
			return this.addRule(predicate, FieldKind.SINGLE_VALUE);
		}

		public Builder containerType(Predicate<Class<?>> predicate) {
			return this.addRule(predicate, FieldKind.CONTAINER);
		}

		public Builder structureType(Predicate<Class<?>> predicate) {
			return this.addRule(predicate, FieldKind.STRUCTURE);
		}

		/** Sets the maximum number of cached runtime types. Zero disables caching. */
		public Builder maximumCacheSize(int maximumCacheSize) {
			this.maximumCacheSize = maximumCacheSize;
			return this;
		}

		public PojoDiffConfiguration build() {
			return new PojoDiffConfiguration(this.singleValueTypes, this.structureTypes, this.rules, this.maximumCacheSize);
		}

		private Builder addRule(Predicate<Class<?>> predicate, FieldKind kind) {
			this.rules.add(new TypeRule(Objects.requireNonNull(predicate, "predicate"), kind));
			return this;
		}
	}
}
