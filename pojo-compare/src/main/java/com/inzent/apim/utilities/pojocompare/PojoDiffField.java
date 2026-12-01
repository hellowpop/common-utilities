package com.inzent.apim.utilities.pojocompare;

import java.lang.reflect.Field;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Result of comparing one declared field. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class PojoDiffField {
	public enum CompareResult {
		EQUAL, DIFFERENT
	}

	@Getter
	private final PojoDiffContext<?> context;
	private final Field field;
	@Getter
	private final Object sourceValue;
	@Getter
	private final Object targetValue;
	private final PojoDiffContext<?> childContext;
	@Getter
	private final CompareResult compareResult;

	/** Returns the declaration without exposing the context's reflective access flag. */
	public Field getField() {
		try {
			return this.field.getDeclaringClass().getDeclaredField(this.field.getName());
		}
		catch (NoSuchFieldException exception) {
			throw new IllegalStateException("Cannot resolve POJO field " + this.field, exception);
		}
	}

	Field declaration() {
		return this.field;
	}

	public Optional<PojoDiffContext<?>> getChildContext() {
		return Optional.ofNullable(this.childContext);
	}

	public boolean isDifferent() {
		return this.compareResult == CompareResult.DIFFERENT;
	}
}
