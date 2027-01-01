package com.osrsmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/** A tool offered to the MCP client. Read-only unless marked with {@link #changesDisplay}. */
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
	private final boolean openWorld;
	private final JsonObject properties = new JsonObject();
	private final JsonArray required = new JsonArray();
	private boolean readOnly = true;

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

	/** A list of item names, or of names with quantities. */
	McpTool itemList(String key, String description, boolean quantities)
	{
		JsonObject name = new JsonObject();
		name.addProperty("type", "string");
		JsonObject entry = name;
		if (quantities)
		{
			JsonObject quantity = new JsonObject();
			quantity.addProperty("type", "integer");
			quantity.addProperty("description", "Default 1");
			JsonObject fields = new JsonObject();
			fields.add("item", name);
			fields.add("quantity", quantity);
			JsonArray needed = new JsonArray();
			needed.add("item");
			entry = new JsonObject();
			entry.addProperty("type", "object");
			entry.add("properties", fields);
			entry.add("required", needed);
			entry.addProperty("additionalProperties", false);
		}
		JsonObject p = new JsonObject();
		p.addProperty("type", "array");
		p.addProperty("description", description);
		p.add("items", entry);
		properties.add(key, p);
		return this;
	}

	/** Marks a tool that changes what RuneLite shows. No tool can act in the game. */
	McpTool changesDisplay()
	{
		readOnly = false;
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
		annotations.addProperty("readOnlyHint", readOnly);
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

	static class ItemRequest
	{
		final String name;
		final int quantity;

		ItemRequest(String name, int quantity)
		{
			this.name = name;
			this.quantity = quantity;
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

		/** One of the allowed values, or null if it is absent. Anything else is refused, so that it cannot look like "nothing found". */
		String choice(String key, String... allowed) throws ToolException
		{
			String s = string(key, null);
			for (String a : allowed)
			{
				if (a.equalsIgnoreCase(s))
				{
					return a;
				}
			}
			if (s != null)
			{
				throw new ToolException("Unknown " + key + " '" + s + "'. Use one of: " + String.join(", ", allowed));
			}
			return null;
		}

		/** Entries given as plain names count as one of that item. */
		List<ItemRequest> items(String key) throws ToolException
		{
			List<ItemRequest> items = new ArrayList<>();
			JsonElement list = json.get(key);
			if (list == null || list.isJsonNull())
			{
				return items;
			}
			if (!list.isJsonArray())
			{
				throw new ToolException("'" + key + "' must be a list");
			}
			for (JsonElement e : list.getAsJsonArray())
			{
				JsonObject o = new JsonObject();
				if (e.isJsonObject())
				{
					o = e.getAsJsonObject();
				}
				else
				{
					o.add("item", e);
				}
				Args entry = new Args(o);
				items.add(new ItemRequest(entry.requiredString("item"), entry.integer("quantity", 1, 1, Integer.MAX_VALUE)));
			}
			return items;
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
