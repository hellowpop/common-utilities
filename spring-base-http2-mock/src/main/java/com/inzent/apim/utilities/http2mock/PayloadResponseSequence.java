package com.inzent.apim.utilities.http2mock;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import com.inzent.apim.utilities.http.mockserver.MockResponse;
import com.inzent.apim.utilities.http.payload.DefaultHttpPayloadGenerator;
import com.inzent.apim.utilities.http.payload.HttpPayloadGenerator;

import io.netty.handler.codec.http.HttpHeaderNames;

final class PayloadResponseSequence implements Supplier<MockResponse>
{
	private static final int MAX_BYTES = 16 * 1024 * 1024;

	private final List<MockResponse> responses;
	private final AtomicInteger index = new AtomicInteger();

	private PayloadResponseSequence(List<MockResponse> responses)
	{
		this.responses = List.copyOf(responses);
	}

	static PayloadResponseSequence prepare(MockServicesProperties.Binding binding)
	{
		List<MockServicesProperties.Payload> payloads = binding.payloads();
		if (payloads.isEmpty())
			throw new IllegalArgumentException("PAYLOAD_SEQUENCE requires payloads for binding " + binding.name());

		HttpPayloadGenerator generator = new DefaultHttpPayloadGenerator();
		List<MockResponse> responses = new ArrayList<>(payloads.size());
		long rawBytesRemaining = MAX_BYTES;
		int encodedBytesRemaining = MAX_BYTES;
		for (int payloadIndex = 0; payloadIndex < payloads.size(); ++payloadIndex)
		{
			MockServicesProperties.Payload payload = payloads.get(payloadIndex);
			try
			{
				if (payload.contentLength() < 0 || payload.contentLength() > rawBytesRemaining)
					throw new IllegalArgumentException("content-length must be nonnegative and total at most 16 MiB");
				rawBytesRemaining -= payload.contentLength();

				int limit = encodedBytesRemaining;
				generator.generate(payload.chunked(), payload.contentType(), payload.contentEncoding(), payload.contentLength(), payload.blockSize(), (headers, input) ->
				{
					try
					{
						byte[] body = input.readNBytes(limit + 1);
						if (body.length > limit)
							throw new IllegalArgumentException("Encoded payloads must total at most 16 MiB");
						responses.add(new MockResponse(200, headers.get(HttpHeaderNames.CONTENT_TYPE), body, headers.get(HttpHeaderNames.CONTENT_ENCODING), payload.chunked()));
					}
					catch (IOException failure)
					{
						throw new UncheckedIOException(failure);
					}
				});
				encodedBytesRemaining -= responses.get(responses.size() - 1).contentLength();
			}
			catch (RuntimeException failure)
			{
				throw new IllegalArgumentException("Invalid payloads[" + payloadIndex + "] for binding " + binding.name() + ": " + failure.getMessage(), failure);
			}
		}
		return new PayloadResponseSequence(responses);
	}

	@Override
	public MockResponse get()
	{
		int last = this.responses.size() - 1;
		return this.responses.get(this.index.getAndUpdate(current -> current == last ? 0 : current + 1));
	}
}
