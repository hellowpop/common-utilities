package com.inzent.apim.utilities.http2mock;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;

final class ConsoleRequestOrigin
{
	private ConsoleRequestOrigin()
	{
	}

	static boolean isSameOrigin(HttpServletRequest request)
	{
		String header = request.getHeader("Origin");
		if (header == null)
			return !"cross-site".equals(request.getHeader("Sec-Fetch-Site"));
		try
		{
			URI origin = URI.create(header);
			URI target = URI.create(request.getRequestURL().toString());
			int port = origin.getPort() == -1 ? ("https".equalsIgnoreCase(origin.getScheme()) ? 443 : 80) : origin.getPort();
			return origin.getHost() != null && origin.getScheme() != null && origin.getUserInfo() == null
					&& origin.getRawQuery() == null && origin.getRawFragment() == null && origin.getRawPath().isEmpty()
					&& origin.getScheme().equalsIgnoreCase(target.getScheme())
					&& origin.getHost().equalsIgnoreCase(target.getHost()) && port == request.getServerPort();
		}
		catch (IllegalArgumentException invalid)
		{
			return false;
		}
	}
}
