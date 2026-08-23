package dev.companionai.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The invalid-decision battery (spec Milestone C): every malformed or
 * out-of-contract decision must be rejected at the shape layer, before any
 * world context is even consulted.
 */
class DecisionShapeTest {
	private static final String VALID_ACTION = """
			{"reply": "I'll harvest the mature wheat and replant the field.",
			 "needs_clarification": false,
			 "tool_calls": [{"name": "farm.maintain",
			   "arguments": {"field_id": "field_a", "crate_id": "crate_a", "mode": "harvest_and_replant"}}]}""";

	private static final String VALID_CLARIFICATION = """
			{"reply": "Do you mean the wheat field by the barn or the one near the river?",
			 "needs_clarification": true,
			 "tool_calls": []}""";

	@Test
	void acceptsSpecActionExample() {
		DecisionValidator.Result result = DecisionValidator.parseShape(VALID_ACTION);
		DecisionValidator.Valid valid = assertInstanceOf(DecisionValidator.Valid.class, result);
		assertEquals("farm.maintain", valid.decision().toolCall().orElseThrow().name());
		assertEquals("field_a", valid.decision().toolCall().orElseThrow().arguments().get("field_id"));
	}

	@Test
	void acceptsSpecClarificationExample() {
		DecisionValidator.Result result = DecisionValidator.parseShape(VALID_CLARIFICATION);
		DecisionValidator.Valid valid = assertInstanceOf(DecisionValidator.Valid.class, result);
		assertTrue(valid.decision().needsClarification());
		assertTrue(valid.decision().toolCall().isEmpty());
	}

	@Test
	void acceptsInspectAndStop() {
		assertInstanceOf(DecisionValidator.Valid.class, DecisionValidator.parseShape(
				"""
				{"reply": "Let me look.", "needs_clarification": false,
				 "tool_calls": [{"name": "farm.inspect", "arguments": {"field_id": "field_a"}}]}"""));
		assertInstanceOf(DecisionValidator.Valid.class, DecisionValidator.parseShape(
				"""
				{"reply": "Stopping.", "needs_clarification": false,
				 "tool_calls": [{"name": "farm.stop", "arguments": {}}]}"""));
	}

	@ParameterizedTest
	@ValueSource(strings = {
			// not JSON at all
			"this is not json",
			// not an object
			"[1, 2, 3]",
			// missing required key
			"{\"reply\": \"hi\", \"tool_calls\": []}",
			// extra top-level key (a command smuggled next to valid fields)
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": [], \"command\": \"/give\"}",
			// empty reply
			"{\"reply\": \"\", \"needs_clarification\": false, \"tool_calls\": []}",
			// two tool calls
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"farm.stop\", \"arguments\": {}},"
					+ "{\"name\": \"farm.stop\", \"arguments\": {}}]}",
			// unknown tool (the model may never invent tools)
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"world.destroy\", \"arguments\": {}}]}",
			// missing required mode for maintain
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"farm.maintain\", \"arguments\": {\"field_id\": \"field_a\"}}]}",
			// unknown mode
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"farm.maintain\", \"arguments\": {\"field_id\": \"field_a\", \"mode\": \"burn_everything\"}}]}",
			// unexpected argument (coordinates are never accepted)
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"farm.inspect\", \"arguments\": {\"field_id\": \"field_a\", \"x\": \"120\"}}]}",
			// arguments on stop
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"farm.stop\", \"arguments\": {\"field_id\": \"field_a\"}}]}",
			// non-string argument value
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"farm.inspect\", \"arguments\": {\"field_id\": 42}}]}",
			// extra key inside the tool call
			"{\"reply\": \"hi\", \"needs_clarification\": false, \"tool_calls\": ["
					+ "{\"name\": \"farm.stop\", \"arguments\": {}, \"code\": \"x\"}]}",
			// needs_clarification wrong type
			"{\"reply\": \"hi\", \"needs_clarification\": \"yes\", \"tool_calls\": []}",
	})
	void rejectsMalformedDecisions(String json) {
		assertInstanceOf(DecisionValidator.Invalid.class, DecisionValidator.parseShape(json));
	}

	@Test
	void rejectsOverlongReply() {
		String json = "{\"reply\": \"" + "x".repeat(301)
				+ "\", \"needs_clarification\": false, \"tool_calls\": []}";
		assertInstanceOf(DecisionValidator.Invalid.class, DecisionValidator.parseShape(json));
	}
}
