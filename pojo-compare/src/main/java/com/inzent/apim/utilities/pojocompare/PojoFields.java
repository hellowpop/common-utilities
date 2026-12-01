package com.inzent.apim.utilities.pojocompare;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class PojoFields {
	private PojoFields() {
	}

	static boolean isBean(Class<?> type) {
		Module module = type.getModule();
		String moduleName = module.getName();
		boolean platform = moduleName != null && (moduleName.startsWith("java.") || moduleName.startsWith("jdk."));
		return !platform && !type.isArray() && !Enum.class.isAssignableFrom(type) && !type.isRecord()
				&& !Collection.class.isAssignableFrom(type) && !Map.class.isAssignableFrom(type);
	}

	static List<Field> fields(Class<?> type) {
		List<Field> fields = new ArrayList<>();
		for (Class<?> declaring = type; declaring != Object.class; declaring = declaring.getSuperclass()) {
			Field[] declared = declaring.getDeclaredFields();
			Arrays.sort(declared, Comparator.comparing(Field::getName));
			for (Field field : declared) {
				int modifiers = field.getModifiers();
				if (!Modifier.isStatic(modifiers) && !Modifier.isTransient(modifiers) && !field.isSynthetic()) {
					if (!field.trySetAccessible()) {
						throw new IllegalArgumentException("Cannot access POJO field " + field);
					}
					fields.add(field);
				}
			}
		}
		return fields;
	}

	static Object read(Field field, Object bean) {
		try {
			return field.get(bean);
		}
		catch (IllegalAccessException exception) {
			throw new IllegalArgumentException("Cannot read POJO field " + field, exception);
		}
	}

	static void requireWritable(Field field) {
		if (Modifier.isFinal(field.getModifiers())) {
			throw new IllegalArgumentException("Cannot write final POJO field " + field);
		}
	}

	static void write(Field field, Object bean, Object value) {
		try {
			field.set(bean, value);
		}
		catch (IllegalAccessException exception) {
			throw new IllegalArgumentException("Cannot write POJO field " + field, exception);
		}
	}

	static <T> T instantiate(Class<T> type) {
		try {
			Constructor<T> constructor = type.getDeclaredConstructor();
			if (!constructor.trySetAccessible()) {
				throw new IllegalArgumentException("Cannot access the no-arg constructor of " + type.getName());
			}
			return constructor.newInstance();
		}
		catch (ReflectiveOperationException exception) {
			throw new IllegalArgumentException("Cannot construct POJO " + type.getName() + " using a no-arg constructor", exception);
		}
	}

	static boolean valuesEqual(Object source, Object target) {
		return valuesEqual(source, target, null);
	}

	private static boolean valuesEqual(Object source, Object target, Set<ArrayPair> path) {
		if (source == target) {
			return true;
		}
		if (source == null || target == null) {
			return false;
		}
		Class<?> sourceType = source.getClass();
		Class<?> targetType = target.getClass();
		if (sourceType != targetType && (sourceType.isArray() || targetType.isArray() || isBean(sourceType) || isBean(targetType))) {
			return false;
		}
		if (!(source instanceof Object[] before) || !(target instanceof Object[] after)) {
			return Objects.deepEquals(source, target);
		}
		return arraysEqual(before, after, path == null ? new HashSet<>() : path);
	}

	private static boolean arraysEqual(Object[] before, Object[] after, Set<ArrayPair> path) {
		if (before.length != after.length) {
			return false;
		}
		ArrayPair pair = new ArrayPair(before, after);
		if (!path.add(pair)) {
			return true;
		}
		try {
			for (int index = 0; index < before.length; index++) {
				if (!valuesEqual(before[index], after[index], path)) {
					return false;
				}
			}
			return true;
		}
		finally {
			path.remove(pair);
		}
	}

	static Object copyValue(Object value) {
		return copyValue(value, null);
	}

	private static Object copyValue(Object value, Set<Object> path) {
		if (value == null) {
			return null;
		}
		Class<?> type = value.getClass();
		if (type.isArray()) {
			return copyArray(value, new IdentityHashMap<>());
		}
		if (!isBean(type)) {
			return value;
		}
		return copyBean(value, path == null ? Collections.newSetFromMap(new IdentityHashMap<>()) : path);
	}

	private static Object copyBean(Object bean, Set<Object> path) {
		Class<?> type = bean.getClass();
		if (!path.add(bean)) {
			throw new IllegalArgumentException("Cyclic POJO path at " + type.getName());
		}
		try {
			Object copy = instantiate(type);
			for (Field field : fields(type)) {
				requireWritable(field);
				write(field, copy, copyValue(read(field, bean), path));
			}
			return copy;
		}
		finally {
			path.remove(bean);
		}
	}

	private static Object copyArray(Object value, Map<Object, Object> copies) {
		Object existing = copies.get(value);
		if (existing != null) {
			return existing;
		}
		int length = Array.getLength(value);
		Object copy = Array.newInstance(value.getClass().getComponentType(), length);
		copies.put(value, copy);
		if (value instanceof Object[] elements) {
			Object[] copyElements = (Object[]) copy;
			for (int index = 0; index < length; index++) {
				Object element = elements[index];
				copyElements[index] = element != null && element.getClass().isArray() ? copyArray(element, copies) : element;
			}
		}
		else {
			System.arraycopy(value, 0, copy, 0, length);
		}
		return copy;
	}

	private record ArrayPair(Object source, Object target) {
	}
}
