package com.inzent.apim.utilities.pojocompare;

import java.lang.reflect.Field;
import java.time.ZoneId;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalAmount;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.module.SimpleSerializers;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import com.fasterxml.jackson.dataformat.xml.ser.ToXmlGenerator;

final class PojoDiffExport {
	private static final ObjectMapper JSON = fieldMapper(new ObjectMapper()).registerModule(javaTimeValues());
	private static final ObjectMapper XML = fieldMapper(XmlMapper.builder().enable(ToXmlGenerator.Feature.WRITE_NULLS_AS_XSI_NIL).build());
	private static final ObjectWriter XML_VALUE = JSON.writer().with(JsonWriteFeature.ESCAPE_NON_ASCII);

	private PojoDiffExport() {
	}

	static String toJson(PojoDiffContext<?> context) throws JsonProcessingException {
		Report report = new Report(context.getSource().getClass().getName(), null, entries(context, false));
		return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(report);
	}

	static String toXml(PojoDiffContext<?> context) throws JsonProcessingException {
		Report report = new Report(context.getSource().getClass().getName(), "json", entries(context, true));
		return XML.writerWithDefaultPrettyPrinter().writeValueAsString(report);
	}

	private static ObjectMapper fieldMapper(ObjectMapper mapper) {
		return mapper.setVisibility(PropertyAccessor.ALL, Visibility.NONE).setVisibility(PropertyAccessor.FIELD, Visibility.ANY);
	}

	private static SimpleModule javaTimeValues() {
		SimpleSerializers serializers = new SimpleSerializers() {
			@Override
			public JsonSerializer<?> findSerializer(SerializationConfig config, JavaType type, BeanDescription description) {
				Class<?> runtimeType = type.getRawClass();
				if (runtimeType.getModule() == ZoneId.class.getModule() && runtimeType.getName().startsWith("java.time.")) {
					return super.findSerializer(config, type, description);
				}
				return null;
			}
		};
		serializers.addSerializer(TemporalAccessor.class, ToStringSerializer.instance);
		serializers.addSerializer(TemporalAmount.class, ToStringSerializer.instance);
		serializers.addSerializer(ZoneId.class, ToStringSerializer.instance);
		SimpleModule module = new SimpleModule("pojo-compare-java-time");
		module.setSerializers(serializers);
		return module;
	}

	private static List<Entry> entries(PojoDiffContext<?> context, boolean xml) throws JsonProcessingException {
		List<Entry> entries = new ArrayList<>(context.differences().size());
		for (PojoDiffField diff : context.differences()) {
			Field field = diff.declaration();
			PojoDiffContext<?> child = diff.getChildContext().orElse(null);
			if (child == null) {
				entries.add(new Entry(field.getName(), field.getDeclaringClass().getName(), field.getType().getTypeName(),
						value(diff.getSourceValue(), xml), value(diff.getTargetValue(), xml), null));
			}
			else {
				entries.add(new Entry(field.getName(), field.getDeclaringClass().getName(), field.getType().getTypeName(), null, null, entries(child, xml)));
			}
		}
		return entries;
	}

	private static Object value(Object value, boolean xml) throws JsonProcessingException {
		return xml && value != null ? XML_VALUE.writeValueAsString(value) : value;
	}

	@JacksonXmlRootElement(localName = "diff")
	private record Report(String modelType,
						  @JsonInclude(Include.NON_NULL) @JacksonXmlProperty(isAttribute = true) String valueEncoding,
						  @JacksonXmlElementWrapper(localName = "fields") @JacksonXmlProperty(localName = "field") List<Entry> fields) {
	}

	private record Entry(String name, String declaringType, String fieldType, Object sourceValue, Object targetValue,
						 @JsonInclude(Include.NON_NULL) @JacksonXmlElementWrapper(localName = "fields") @JacksonXmlProperty(localName = "field") List<Entry> fields) {
	}
}
