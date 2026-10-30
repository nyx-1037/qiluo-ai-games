package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureContracts.Length;
import com.qiluo.common.game.AdventureContracts.ScriptId;
import com.qiluo.common.game.AdventureModelProtocol;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.adventure.AdventureRules;
import com.qiluo.system.game.adventure.AdventureValidator;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 结构与可达性验证不依赖真实模型的自我保证。 */
class AdventureValidatorTest {
  static Stream<Consumer<ObjectNode>> corruptions() {
    return Stream.of(
        answer -> answer.put("health", 100),
        answer -> answer.put("text", " "),
        answer -> answer.put("text", "长".repeat(3000)),
        answer -> answer.putArray("entities").add("future-place"),
        answer -> answer.putArray("entities").add("hero").add("hero"),
        answer -> answer.putArray("options"),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("id", "SHARE"),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("id", "TALK"),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("cost", -1),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("cost", "1"),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("cost", 1.0),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("cost", 2),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("reward", 0),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("kind", "SET_HEALTH"),
        answer -> ((ObjectNode) answer.path("options").get(0)).put("label", "长".repeat(101)),
        answer -> ((ObjectNode) answer.path("challenge")).put("targetId", "person-3"),
        answer -> ((ObjectNode) answer.path("challenge")).put("kind", "CHANGE_RULES"),
        answer -> ((ObjectNode) answer.path("challenge")).putArray("choiceIds").add("SEARCH"),
        answer -> ((ObjectNode) answer.path("challenge")).putArray("choiceIds").add("TALK").add("TALK"),
        answer -> answer.remove("challenge"));
  }

  @ParameterizedTest
  @MethodSource("corruptions")
  void Validate_InvalidStructureOrUnreachableOptions_Rejects(Consumer<ObjectNode> mutate) {
    ObjectNode state = AdventureRules.initial(ScriptId.HARBOR, Length.SHORT);
    ObjectNode context = object();
    context.set("choices", AdventureValidator.candidates(state));
    ObjectNode answer = AdventureServiceTest.answer(context);
    assertDoesNotThrow(() -> AdventureValidator.scene(state, answer, AdventureModelProtocol.PLAN));
    mutate.accept(answer);
    assertThrows(GameException.class, () -> AdventureValidator.scene(state, answer, AdventureModelProtocol.PLAN));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}{}", "[]", "{\"verdict\":\"ALLOW\",\"verdict\":\"BLOCK\"}", "```json\n{}\n```"})
  void Parse_DuplicateTrailingOrWrongRoot_Rejects(String json) {
    assertThrows(GameException.class, () -> AdventureModelProtocol.read(json));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"verdict\":\"ALLOW\",\"reason\":\"VIOLENCE\"}",
      "{\"verdict\":\"BLOCK\",\"reason\":\"NONE\"}",
      "{\"verdict\":\"ALLOW\",\"reason\":\"NONE\",\"safe\":true}",
      "{\"verdict\":\"SAFE\",\"reason\":\"NONE\"}",
      "{\"verdict\":true,\"reason\":\"NONE\"}"})
  void Review_UnstructuredOrContradictoryAssurance_Rejects(String json) {
    assertThrows(GameException.class, () -> AdventureModelProtocol.validate(AdventureModelProtocol.OUTPUT,
        AdventureModelProtocol.read(json)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"choiceId\":\"TALK\",\"needsInput\":true}",
      "{\"choiceId\":\"\",\"needsInput\":false}", "{\"choiceId\":\"TALK\",\"needsInput\":\"false\"}"})
  void Intent_ContradictoryOrCoercedResult_Rejects(String json) {
    assertThrows(GameException.class, () -> AdventureModelProtocol.validate(AdventureModelProtocol.INTENT,
        AdventureModelProtocol.read(json)));
  }
}
