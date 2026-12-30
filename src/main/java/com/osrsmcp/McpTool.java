package com.osrsmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** A read-only tool offered to the MCP client. */
class McpTool
{
	interface Handler
	{
		JsonElement call(Args args) throws Exception;
	}

	final String name;
	final String title;
	final String description;
	final Handler handler;
	/** True if the tool reaches out to the internet, rather than only reading the game client. */
	final boolean openWorld;
	private final JsonObject properties = new JsonObject();
	private final JsonArray required = new JsonArray();

	McpTool(String name, String title, String description, boolean openWorld, Handler handler)
	{
		this.name = name;
		this.title = title;
		this.description = description;
		this.openWorld = openWorld;
		this.handler = handler;
	}

	McpTool param(String key, String type, String description, String... allowed)
	{
		JsonObject p = new JsonObject();
		p.addProperty("type", type);
		p.addProperty("description", description);
		if (allowed.length > 0)
		{
			JsonArray values = new JsonArray();
			for (String s : allowed)
			{
				values.add(s);
			}
			p.add("enum", values);
		}
		properties.add(key, p);
		return this;
	}

	McpTool require(String key)
	{
		required.add(key);
		return this;
	}

	JsonObject describe()
	{
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "object");
		schema.add("properties", properties);
		if (required.size() > 0)
		{
			schema.add("required", required);
		}
		schema.addProperty("additionalProperties", false);

		JsonObject annotations = new JsonObject();
		annotations.addProperty("readOnlyHint", true);
		annotations.addProperty("destructiveHint", false);
		annotations.addProperty("idempotentHint", true);
		annotations.addProperty("openWorldHint", openWorld);

		JsonObject o = new JsonObject();
		o.addProperty("name", name);
		o.addProperty("title", title);
		o.addProperty("description", description);
		o.add("inputSchema", schema);
		o.add("annotations", annotations);
		return o;
	}

	/** Thrown for problems the model or player can act on; the message is shown to the model. */
	static class ToolException extends Exception
	{
		ToolException(String message)
		{
			super(message);
		}
	}

	static class Args
	{
		private final JsonObject json;

		Args(JsonObject json)
		{
			this.json = json;
		}

		String string(String key, String fallback) throws ToolException
		{
			JsonElement e = json.get(key);
			if (e == null || e.isJsonNull())
			{
				return fallback;
			}
			if (!e.isJsonPrimitive())
			{
				throw new ToolException("'" + key + "' must be text");
			}
			String s = e.getAsString().trim();
			return s.isEmpty() ? fallback : s;
		}

		String requiredString(String key) throws ToolException
		{
			String s = string(key, null);
			if (s == null)
			{
				throw new ToolException("'" + key + "' is required");
			}
			return s;
		}

		int integer(String key, int fallback, int min, int max) throws ToolException
		{
			JsonElement e = json.get(key);
			if (e == null || e.isJsonNull())
			{
				return fallback;
			}
			try
			{
				return Math.max(min, Math.min(max, (int) e.getAsDouble()));
			}
			catch (RuntimeException ex)
			{
				throw new ToolException("'" + key + "' must be a number");
			}
		}
	}
}
