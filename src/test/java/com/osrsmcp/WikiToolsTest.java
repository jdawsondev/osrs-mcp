package com.osrsmcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import org.junit.Test;

public class WikiToolsTest
{
	@Test
	public void cutsSectionsByByteOffsetIncludingSubsections() throws Exception
	{
		// "é" is two bytes, so byte and character offsets differ.
		String text = "é intro\n==A==\none\n===B===\ntwo\n==C==\nthree";
		JsonArray sections = new Gson().fromJson("[{\"toclevel\":1,\"line\":\"A\",\"number\":\"1\",\"byteoffset\":9},"
			+ "{\"toclevel\":2,\"line\":\"<i>B</i>\",\"number\":\"1.1\",\"byteoffset\":19},"
			+ "{\"toclevel\":1,\"line\":\"C\",\"number\":\"2\",\"byteoffset\":31}]", JsonArray.class);
		assertEquals("==A==\none\n===B===\ntwo\n", WikiTools.section(text, sections, "a"));
		assertEquals("===B===\ntwo\n", WikiTools.section(text, sections, "B"));
		assertEquals("==C==\nthree", WikiTools.section(text, sections, "2"));
		assertThrows(McpTool.ToolException.class, () -> WikiTools.section(text, sections, "D"));
	}
}
