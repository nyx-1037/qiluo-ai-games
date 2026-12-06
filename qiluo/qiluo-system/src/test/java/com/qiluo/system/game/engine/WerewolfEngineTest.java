package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.action;
import static com.qiluo.system.game.engine.EngineTestSupport.ids;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 狼人杀夜晚子阶段、白天讨论、投票放逐、胜负与白名单视图的纯规则测试。 */
class WerewolfEngineTest {
  private static final String NIGHT = "WEREWOLF_NIGHT";
  private static final String SPEAK = "WEREWOLF_SPEAK";
  private static final String VOTE = "WEREWOLF_VOTE";
  private static final String[] SIX = {"WOLF", "WOLF", "SEER", "WITCH", "VILLAGER", "VILLAGER"};
  private static final String[] EIGHT = {
    "WOLF", "WOLF", "WOLF", "SEER", "WITCH", "VILLAGER", "VILLAGER", "VILLAGER"
  };

  private final GameEngine engine = new WerewolfEngine();

  @Test
  void initial_SixAndEightPlayers_ConfiguresRolesAndOpensNight() {
    assertEquals("WEREWOLF", engine.type());
    ObjectNode six = engine.initial(6, 7);
    assertEquals("WEREWOLF", six.path("type").asText());
    assertEquals("NIGHT", six.path("phase").asText());
    assertEquals("NIGHT", six.path("werewolf").path("phase").asText());
    assertEquals("WOLF", six.path("werewolf").path("step").asText());
    assertEquals(1, six.path("werewolf").path("day").asInt());
    assertEquals(6, six.path("werewolf").path("alive").size());
    assertEquals(6, six.path("werewolf").path("players").size());
    assertEquals(Map.of("WOLF", 2, "SEER", 1, "WITCH", 1, "VILLAGER", 2), roleCounts(six));
    assertEquals(firstSeat(six, "WOLF"), six.path("turn").asInt());
    assertEquals(1, six.path("werewolf").path("chat").size());
    assertEquals("NIGHT", six.path("werewolf").path("chat").path(0).path("kind").asText());
    assertEquals(2, six.path("private").path("chatSeq").asInt());
    assertTrue(six.path("werewolf").path("winnerTeam").isNull());
    assertFalse(six.has("ruleVersion"));

    ObjectNode eight = engine.initial(8, 7);
    assertEquals(8, eight.path("werewolf").path("alive").size());
    assertEquals(Map.of("WOLF", 3, "SEER", 1, "WITCH", 1, "VILLAGER", 3), roleCounts(eight));
  }

  @Test
  void initial_InvalidPlayersOrVariant_Rejects() {
    assertThrows(IllegalArgumentException.class, () -> engine.initial(4, 1));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(5, 1));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(7, 1));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(0, 1));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(6, 1, "8"));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(8, 1, "6"));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(6, 1, "standard"));
    assertEquals(engine.initial(6, 3), engine.initial(6, 3, "6"));
    assertEquals(engine.initial(8, 3), engine.initial(8, 3, ""));
    assertEquals(engine.initial(8, 3), engine.initial(8, 3, null));
  }

  @Test
  void initial_SameSeed_KeepsRolesAndDifferentSeedShuffles() {
    for (long seed = 0; seed < 8; seed++) {
      assertEquals(engine.initial(6, seed), engine.initial(6, seed));
      assertEquals(engine.initial(8, seed), engine.initial(8, seed));
    }
    assertNotEquals(engine.initial(6, 1), engine.initial(6, 2));
    assertEquals(roleCounts(engine.initial(6, 99)), roleCounts(engine.initial(6, 1)));
  }

  @Test
  void apply_NightSubPhases_FollowRoleOrderAndSettleOnce() {
    ObjectNode state = night(SIX);
    assertEquals(0, state.path("turn").asInt());
    ObjectNode wolf = step(state, action(NIGHT).put("targetSeat", 4));
    assertEquals("SEER", wolf.path("werewolf").path("step").asText());
    assertEquals(2, wolf.path("turn").asInt());
    assertEquals(4, wolf.path("private").path("night").path("wolfTarget").asInt());
    ObjectNode seer = step(wolf, action(NIGHT).put("targetSeat", 1));
    assertEquals("WITCH", seer.path("werewolf").path("step").asText());
    assertEquals(3, seer.path("turn").asInt());
    assertEquals(1, seer.path("private").path("night").path("seerTarget").asInt());
    assertTrue(seer.path("werewolf").path("alive").path(4).asBoolean());

    ObjectNode settled = step(seer, action(NIGHT).put("save", false));
    assertEquals("DISCUSSION", settled.path("phase").asText());
    assertEquals("DISCUSSION", settled.path("werewolf").path("phase").asText());
    assertFalse(settled.path("werewolf").path("alive").path(4).asBoolean());
    assertEquals("VILLAGER", settled.path("werewolf").path("players").path(4).path("role").asText());
    assertEquals(List.of(4), ids(settled.path("werewolf").path("lastDeaths")));
    assertEquals(-1, settled.path("private").path("night").path("wolfTarget").asInt());
    assertEquals(-1, settled.path("private").path("night").path("seerTarget").asInt());
    assertFalse(settled.path("private").path("night").path("save").asBoolean());
    assertEquals(-1, settled.path("private").path("night").path("poisonTarget").asInt());
    assertEquals(1, settled.path("private").path("seerChecks").size());
    assertEquals(1, settled.path("private").path("seerChecks").path(0).path("seat").asInt());
    assertTrue(settled.path("private").path("seerChecks").path(0).path("wolf").asBoolean());
    assertEquals(1, settled.path("private").path("seerChecks").path(0).path("day").asInt());
    assertTrue(chatTexts(settled).contains("5 号倒下了，身份是村民。"));
  }

  @Test
  void apply_EightPlayers_NightUsesSmallestSeatOfEachRole() {
    ObjectNode state = night(EIGHT);
    assertEquals(0, state.path("turn").asInt());
    assertEquals(5, engine.legalActions(state, 0).size());
    ObjectNode wolf = step(state, action(NIGHT).put("targetSeat", 5));
    assertEquals("SEER", wolf.path("werewolf").path("step").asText());
    assertEquals(3, wolf.path("turn").asInt());
    ObjectNode seer = step(wolf, action(NIGHT).put("targetSeat", 0));
    assertEquals("WITCH", seer.path("werewolf").path("step").asText());
    assertEquals(4, seer.path("turn").asInt());
    ObjectNode settled = step(seer, action(NIGHT).put("save", false));
    assertEquals("DISCUSSION", settled.path("phase").asText());
    assertFalse(settled.path("werewolf").path("alive").path(5).asBoolean());
    assertEquals(List.of(0, 1, 2, 3, 4, 6, 7), ids(settled.path("werewolf").path("speechOrder")));
  }

  @Test
  void apply_NightRoleDead_SkipsSubPhase() {
    // 预言家出局时跳过查验子阶段；先放逐一名狼人，避免夜晚击杀后直接终局。
    ObjectNode noSeer = night(SIX);
    kill(noSeer, 2);
    kill(noSeer, 1);
    ObjectNode afterWolf = step(noSeer, action(NIGHT).put("targetSeat", 4));
    assertEquals("WITCH", afterWolf.path("werewolf").path("step").asText());
    assertEquals(3, afterWolf.path("turn").asInt());
    ObjectNode settled = step(afterWolf, action(NIGHT).put("save", false));
    assertEquals("DISCUSSION", settled.path("phase").asText());
    assertTrue(settled.path("private").path("seerChecks").isEmpty());

    ObjectNode noWitch = night(SIX);
    kill(noWitch, 3);
    kill(noWitch, 1);
    ObjectNode wolf = step(noWitch, action(NIGHT).put("targetSeat", 4));
    assertEquals("SEER", wolf.path("werewolf").path("step").asText());
    ObjectNode seer = step(wolf, action(NIGHT).put("targetSeat", 5));
    assertEquals("DISCUSSION", seer.path("phase").asText());
    assertFalse(seer.path("werewolf").path("alive").path(4).asBoolean());
    assertEquals(1, seer.path("private").path("seerChecks").size());
  }

  @Test
  void apply_SeerCheck_RecordedAndVisibleOnlyToSeer() {
    ObjectNode settled = resolveNight(night(SIX), 4, 1, false, -1);
    assertEquals(1, settled.path("private").path("seerChecks").size());
    ObjectNode seer = engine.view(settled, 2);
    JsonNode checks = seer.path("werewolf").path("you").path("seerChecks");
    assertEquals(1, checks.size());
    assertEquals(1, checks.path(0).path("seat").asInt());
    assertTrue(checks.path(0).path("wolf").asBoolean());
    for (int seat : new int[] {0, 1, 3, 4, 5}) {
      ObjectNode other = engine.view(settled, seat);
      assertTrue(other.path("werewolf").path("you").path("seerChecks").isEmpty());
      assertFalse(other.has("private"));
    }
  }

  @Test
  void apply_WitchAntidote_SavesVictimAndConsumesPotion() {
    ObjectNode settled = resolveNight(night(SIX), 3, 4, true, -1);
    assertTrue(settled.path("werewolf").path("alive").path(3).asBoolean());
    assertFalse(settled.path("private").path("witch").path("antidote").asBoolean());
    assertTrue(settled.path("private").path("witch").path("poison").asBoolean());
    assertTrue(settled.path("werewolf").path("lastDeaths").isEmpty());
    assertTrue(chatTexts(settled).contains("昨夜是平安夜。"));
  }

  @Test
  void apply_WitchPoison_KillsTargetAndConsumesPotion() {
    ObjectNode settled = resolveNight(night(SIX), 4, 5, false, 0);
    assertFalse(settled.path("werewolf").path("alive").path(4).asBoolean());
    assertFalse(settled.path("werewolf").path("alive").path(0).asBoolean());
    assertFalse(settled.path("private").path("witch").path("poison").asBoolean());
    assertTrue(settled.path("private").path("witch").path("antidote").asBoolean());
    assertEquals(List.of(4, 0), ids(settled.path("werewolf").path("lastDeaths")));
    assertEquals("DISCUSSION", settled.path("phase").asText());
  }

  @Test
  void apply_WitchBareAction_DoesNothing() {
    ObjectNode state = witchTurn();
    ObjectNode settled = step(state, action(NIGHT));
    assertEquals("DISCUSSION", settled.path("phase").asText());
    assertTrue(settled.path("private").path("witch").path("antidote").asBoolean());
    assertTrue(settled.path("private").path("witch").path("poison").asBoolean());
    assertFalse(settled.path("werewolf").path("alive").path(4).asBoolean());
  }

  @Test
  void apply_WitchInvalidChoices_RejectWithoutMutation() {
    ObjectNode state = witchTurn();
    ObjectNode before = state.deepCopy();
    List<ObjectNode> invalid =
        List.of(
            action(NIGHT).put("targetSeat", 4),
            action(NIGHT).put("save", "true"),
            action(NIGHT).put("poisonTarget", 3),
            action(NIGHT).put("poisonTarget", 9),
            action(NIGHT).put("poisonTarget", 1.5),
            action(NIGHT).put("extra", 1));
    for (ObjectNode intent : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 3, intent));
      assertEquals(before, state);
    }
    ObjectNode noAntidote = state.deepCopy();
    ((ObjectNode) noAntidote.path("private").path("witch")).put("antidote", false);
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(noAntidote, 3, action(NIGHT).put("save", true)));
    ObjectNode noPoison = state.deepCopy();
    ((ObjectNode) noPoison.path("private").path("witch")).put("poison", false);
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(noPoison, 3, action(NIGHT).put("poisonTarget", 4)));
    ObjectNode deadTarget = state.deepCopy();
    kill(deadTarget, 5);
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(deadTarget, 3, action(NIGHT).put("poisonTarget", 5)));
    assertEquals(before, state);
  }

  @Test
  void apply_NightInvalidTargets_RejectWithoutMutation() {
    ObjectNode state = night(SIX);
    ObjectNode before = state.deepCopy();
    List<ObjectNode> invalid =
        List.of(
            action(NIGHT),
            action(NIGHT).put("targetSeat", 1),
            action(NIGHT).put("targetSeat", 0),
            action(NIGHT).put("targetSeat", 6),
            action(NIGHT).put("targetSeat", -1),
            action(NIGHT).put("targetSeat", "4"),
            action(NIGHT).put("save", false),
            action(NIGHT).put("targetSeat", 4).put("poisonTarget", 4),
            action(SPEAK).put("targetSeat", 4),
            action(VOTE).put("targetSeat", 4));
    for (ObjectNode intent : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, intent));
      assertEquals(before, state);
    }
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 1, action(NIGHT)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 6, action(NIGHT)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, null));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(null, 0, action(NIGHT)));
    ObjectNode wolf = step(state, action(NIGHT).put("targetSeat", 4));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(wolf, 2, action(NIGHT).put("targetSeat", 2)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(wolf, 2, action(NIGHT).put("save", false).put("targetSeat", 5)));
  }

  @Test
  void apply_Discussion_UsesFallbackSpeechAndRaisesSuspicion() {
    ObjectNode day = resolveNight(night(SIX), 4, 5, false, -1);
    assertEquals(List.of(0, 1, 2, 3, 5), ids(day.path("werewolf").path("speechOrder")));
    assertEquals(0, day.path("turn").asInt());
    ObjectNode spoken = step(day, action(SPEAK).put("targetSeat", 3));
    assertEquals(1, spoken.path("turn").asInt());
    JsonNode chat = lastChat(spoken);
    assertEquals("SPEECH", chat.path("kind").asText());
    assertEquals(0, chat.path("seat").asInt());
    assertEquals(3, chat.path("targetSeat").asInt());
    assertEquals("我只是个普通村民。4 号 的发言有点绕，我想听听他怎么解释。", chat.path("text").asText());
    assertEquals(1, spoken.path("private").path("suspicion").path(3).asInt());
    assertEquals(List.of(1, 2, 3, 5), ids(spoken.path("werewolf").path("speechOrder")));

    ObjectNode second = step(spoken, action(SPEAK));
    assertEquals("我只是个普通村民，昨晚的信息太少，先听听大家的判断。", lastChat(second).path("text").asText());
    assertEquals(2, second.path("turn").asInt());
    ObjectNode seer = step(second, action(SPEAK));
    assertEquals("我有一些信息，但现在还不适合完全摊开。", lastChat(seer).path("text").asText());
    ObjectNode witch = step(seer, action(SPEAK));
    assertEquals("昨晚的情况有些复杂，我先听听大家的判断。", lastChat(witch).path("text").asText());
    ObjectNode voted = finishDiscussion(witch);
    assertEquals("VOTE", voted.path("phase").asText());
    assertEquals("VOTE", voted.path("werewolf").path("phase").asText());
    assertEquals(List.of(0, 1, 2, 3, 5), ids(voted.path("werewolf").path("voteOrder")));
    assertEquals(0, voted.path("turn").asInt());
    assertTrue(chatTexts(voted).contains("发言结束，开始投票。"));
  }

  @Test
  void apply_Speech_UsesMessageAndRejectsInvalidText() {
    ObjectNode day = resolveNight(night(SIX), 4, 5, false, -1);
    ObjectNode spoken =
        step(day, action(SPEAK).put("targetSeat", 3).put("message", "  我怀疑 4 号  "));
    assertEquals("我怀疑 4 号", lastChat(spoken).path("text").asText());
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(day, 0, action(SPEAK).put("message", "字".repeat(241))));
    assertThrows(
        IllegalArgumentException.class, () -> engine.apply(day, 0, action(SPEAK).put("message", 1)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(day, 0, action(SPEAK).put("targetSeat", 0)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(day, 0, action(SPEAK).put("targetSeat", 4)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(day, 0, action(SPEAK).put("targetSeat", 3).put("extra", 1)));
    ObjectNode limit = step(day, action(SPEAK).put("message", "字".repeat(240)));
    assertEquals(240, lastChat(limit).path("text").asText().length());
  }

  @Test
  void apply_SecondDay_RotatesSpeechOrder() {
    ObjectNode day = resolveNight(night(SIX), 4, 5, false, -1);
    ObjectNode voted = voteAll(finishDiscussion(day), new int[] {1, 0, 1, 1, -1, 1});
    assertEquals(2, voted.path("werewolf").path("day").asInt());
    assertEquals("NIGHT", voted.path("phase").asText());
    ObjectNode nextDay = resolveNight(voted, 5, 3, false, -1);
    assertEquals(List.of(2, 3, 0), ids(nextDay.path("werewolf").path("speechOrder")));
    assertEquals(2, nextDay.path("turn").asInt());
  }

  @Test
  void apply_VoteUniqueMaximum_ExilesAndRevealsRole() {
    ObjectNode day = resolveNight(night(SIX), 4, 5, false, -1);
    ObjectNode voted = voteAll(finishDiscussion(day), new int[] {1, 0, 1, 1, -1, 1});
    assertFalse(voted.path("werewolf").path("alive").path(1).asBoolean());
    assertEquals("WOLF", voted.path("werewolf").path("players").path(1).path("role").asText());
    assertTrue(chatTexts(voted).contains("2 号被放逐，身份是狼人。"));
    assertEquals(8, voted.path("private").path("suspicion").path(1).asInt());
    assertEquals(2, voted.path("private").path("suspicion").path(0).asInt());
    assertFalse(voted.path("finished").asBoolean());
  }

  @Test
  void apply_VoteTie_ExilesNobodyAndWritesReveal() {
    ObjectNode day = resolveNight(night(SIX), 4, 5, false, -1);
    ObjectNode voted = voteAll(finishDiscussion(day), new int[] {3, 3, 5, 5, -1, 1});
    assertTrue(voted.path("werewolf").path("alive").path(3).asBoolean());
    assertTrue(voted.path("werewolf").path("alive").path(5).asBoolean());
    assertTrue(chatTexts(voted).contains("平票，本轮无人被放逐。"));
    assertEquals(2, voted.path("werewolf").path("day").asInt());
    assertEquals("NIGHT", voted.path("phase").asText());
  }

  @Test
  void apply_VoteInvalidTargets_RejectWithoutMutation() {
    ObjectNode voting = finishDiscussion(resolveNight(night(SIX), 4, 5, false, -1));
    ObjectNode before = voting.deepCopy();
    List<ObjectNode> invalid =
        List.of(
            action(VOTE),
            action(VOTE).put("targetSeat", 0),
            action(VOTE).put("targetSeat", 4),
            action(VOTE).put("targetSeat", 6),
            action(VOTE).put("targetSeat", 1).put("extra", 1),
            action(SPEAK).put("targetSeat", 1),
            action(NIGHT).put("targetSeat", 1));
    for (ObjectNode intent : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(voting, 0, intent));
      assertEquals(before, voting);
    }
  }

  @Test
  void apply_AllWolvesOut_VillageWins() {
    ObjectNode state = night(SIX);
    kill(state, 1);
    ObjectNode day = resolveNight(state, 4, 5, false, -1);
    ObjectNode finished = voteAll(finishDiscussion(day), new int[] {2, -1, 0, 0, -1, 0});
    assertTrue(finished.path("finished").asBoolean());
    assertEquals("FINISHED", finished.path("phase").asText());
    assertEquals("FINISHED", finished.path("werewolf").path("phase").asText());
    assertEquals("VILLAGE", finished.path("werewolf").path("winnerTeam").asText());
    assertEquals("狼人全部出局", finished.path("werewolf").path("winReason").asText());
    assertEquals(2, finished.path("winner").asInt());
    for (JsonNode player : finished.path("werewolf").path("players")) {
      assertTrue(player.has("role"));
      assertEquals(0, player.path("votes").asInt());
    }
    assertTrue(finished.path("werewolf").path("voteOrder").isEmpty());
    assertTrue(finished.path("werewolf").path("speechOrder").isEmpty());
    assertTrue(finished.path("werewolf").path("votes").isEmpty());
    assertTrue(chatTexts(finished).contains("游戏结束：好人阵营获胜（狼人全部出局）。"));
    assertTrue(engine.legalActions(finished, finished.path("turn").asInt()).isEmpty());
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(finished, 0, action(VOTE).put("targetSeat", 2)));
  }

  @Test
  void apply_WolvesOutnumberVillagers_WolvesWin() {
    ObjectNode state = night(SIX);
    kill(state, 2);
    kill(state, 3);
    kill(state, 4);
    ObjectNode finished = step(state, action(NIGHT).put("targetSeat", 5));
    assertTrue(finished.path("finished").asBoolean());
    assertEquals("WOLVES", finished.path("werewolf").path("winnerTeam").asText());
    assertEquals("狼人人数不少于好人", finished.path("werewolf").path("winReason").asText());
    assertEquals(0, finished.path("winner").asInt());
    assertTrue(chatTexts(finished).contains("游戏结束：狼人阵营获胜（狼人人数不少于好人）。"));
    assertTrue(engine.legalActions(finished, 0).isEmpty());
  }

  @Test
  void view_AnySeat_NeverLeaksPrivateStateOrOtherRoles() {
    ObjectNode settled = resolveNight(night(SIX), 4, 1, false, -1);
    for (int seat = 0; seat < 6; seat++) {
      ObjectNode visible = engine.view(settled, seat);
      assertEquals(
          Set.of("type", "turn", "phase", "winner", "finished", "werewolf"),
          fieldNames(visible));
      assertFalse(visible.has("private"));
      String text = visible.toString();
      assertFalse(text.contains("suspicion"));
      assertFalse(text.contains("chatSeq"));
      assertFalse(text.contains("wolfTarget"));
      assertFalse(text.contains("seerTarget"));
      assertFalse(text.contains("poisonTarget"));
      assertFalse(text.contains("antidote\":true") && !"WITCH".equals(role(settled, seat)));
      for (JsonNode player : visible.path("werewolf").path("players")) {
        if (player.path("alive").asBoolean()) {
          assertFalse(player.has("role"));
        } else {
          assertEquals(role(settled, player.path("seat").asInt()), player.path("role").asText());
        }
      }
      String role = role(settled, seat);
      JsonNode you = visible.path("werewolf").path("you");
      assertEquals(role, you.path("role").asText());
      if ("WOLF".equals(role)) {
        assertEquals(1, you.path("teammates").size());
      } else {
        assertTrue(you.path("teammates").isEmpty());
      }
      if (!"SEER".equals(role)) {
        assertTrue(you.path("seerChecks").isEmpty());
      }
      boolean witch = "WITCH".equals(role);
      assertEquals(witch, you.path("witch").path("antidote").asBoolean());
      assertEquals(witch, you.path("witch").path("poison").asBoolean());
      List<ObjectNode> legal = engine.legalActions(settled, seat);
      JsonNode actions = visible.path("werewolf").path("actions");
      assertEquals(legal.size(), actions.size());
      for (int index = 0; index < legal.size(); index++) {
        assertEquals(legal.get(index), actions.path(index));
      }
    }
    assertThrows(IllegalArgumentException.class, () -> engine.view(settled, -1));
    assertThrows(IllegalArgumentException.class, () -> engine.view(settled, 6));
  }

  @Test
  void view_WitchStep_ExposesVictimOnlyToWitch() {
    ObjectNode state = witchTurn();
    assertEquals(4, engine.view(state, 3).path("werewolf").path("you").path("witchVictim").asInt());
    assertFalse(engine.view(state, 2).path("werewolf").path("you").has("witchVictim"));
    assertFalse(engine.view(state, 0).path("werewolf").path("you").has("witchVictim"));
    ObjectNode settled = step(state, action(NIGHT).put("save", false));
    assertFalse(engine.view(settled, 3).path("werewolf").path("you").has("witchVictim"));
  }

  @Test
  void apply_ChatBeyondLimit_KeepsNewest120() {
    ObjectNode state = night(SIX);
    ArrayNode chat = (ArrayNode) state.path("werewolf").path("chat");
    for (int id = 1; id <= 200; id++) {
      chat.add(object().put("id", id).put("kind", "SYSTEM").put("day", 1).put("text", "历史 " + id));
    }
    ObjectNode settled = resolveNight(state, 4, 5, false, -1);
    ArrayNode result = (ArrayNode) settled.path("werewolf").path("chat");
    assertEquals(120, result.size());
    assertTrue(result.path(0).path("id").asInt() > 1);
    assertTrue(result.path(119).path("text").asText().contains("白天讨论"));
  }

  @Test
  void apply_KeepsExistingRuleVersionWithoutWritingOne() {
    ObjectNode state = night(SIX).put("ruleVersion", "werewolf-qiluo-v1");
    ObjectNode next = step(state, action(NIGHT).put("targetSeat", 4));
    assertEquals("werewolf-qiluo-v1", next.path("ruleVersion").asText());
    assertFalse(engine.initial(6, 1).has("ruleVersion"));
  }

  @Test
  void legalActions_TurnFinishedAndSeatBounds() {
    ObjectNode state = night(SIX);
    assertEquals(4, engine.legalActions(state, 0).size());
    assertTrue(engine.legalActions(state, 1).isEmpty());
    assertTrue(engine.legalActions(state, 2).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> engine.legalActions(state, 6));
    assertThrows(IllegalArgumentException.class, () -> engine.legalActions(state, -1));
    assertEquals(engine.legalActions(state, 0), engine.candidateActions(state, 0));

    ObjectNode witch = witchTurn();
    assertEquals(12, engine.legalActions(witch, 3).size());
    assertTrue(engine.legalActions(witch, 3).contains(action(NIGHT).put("save", true)));
    assertTrue(engine.legalActions(witch, 3).contains(action(NIGHT).put("save", false).put("poisonTarget", 0)));

    ObjectNode day = resolveNight(night(SIX), 4, 5, false, -1);
    assertEquals(5, engine.legalActions(day, 0).size());
    assertTrue(engine.legalActions(day, 0).contains(action(SPEAK)));
    ObjectNode voting = finishDiscussion(day);
    assertEquals(4, engine.legalActions(voting, 0).size());
    assertTrue(engine.legalActions(voting, 0).stream()
        .allMatch(item -> VOTE.equals(item.path("type").asText())));
  }

  @Test
  void chooseLocal_Night_UsesSuspicionAndWitchRules() {
    ObjectNode state = night(SIX);
    assertEquals(action(NIGHT).put("targetSeat", 2), engine.chooseLocal(state, 0, "激进", 5));
    setSuspicion(state, 5, 3);
    assertEquals(action(NIGHT).put("targetSeat", 5), engine.chooseLocal(state, 0, "激进", 5));

    ObjectNode witch = witchTurn();
    assertEquals(action(NIGHT).put("save", false), engine.chooseLocal(witch, 3, null, 1));
    ObjectNode victim = night(SIX);
    victim = step(victim, action(NIGHT).put("targetSeat", 3));
    victim = step(victim, action(NIGHT).put("targetSeat", 5));
    assertEquals(action(NIGHT).put("save", true), engine.chooseLocal(victim, 3, "稳健", 3));
    setSuspicion(victim, 0, 5);
    assertEquals(
        action(NIGHT).put("save", true).put("poisonTarget", 0),
        engine.chooseLocal(victim, 3, "稳健", 3));
    assertTrue(engine.legalActions(victim, 3).contains(engine.chooseLocal(victim, 3, "稳健", 3)));
  }

  @Test
  void chooseLocal_SeerPrefersUncheckedAndVoteWeightsChecks() {
    ObjectNode voting = finishDiscussion(resolveNight(night(SIX), 4, 5, false, -1));
    setSuspicion(voting, 5, 9);
    assertEquals(action(VOTE).put("targetSeat", 5), engine.chooseLocal(voting, 0, "稳健", 3));
    setSuspicion(voting, 1, 20);
    assertEquals(action(VOTE).put("targetSeat", 5), engine.chooseLocal(voting, 0, "稳健", 3));
    voting.put("turn", 2);
    ArrayNode checks = (ArrayNode) voting.path("private").path("seerChecks");
    checks.add(object().put("seat", 1).put("wolf", true).put("day", 1));
    assertEquals(action(VOTE).put("targetSeat", 1), engine.chooseLocal(voting, 2, "稳健", 3));
    assertFalse(engine.chooseLocal(voting, 2, "稳健", 3).has("message"));
  }

  @Test
  void chooseLocal_Speech_OmitsMessageAndStaysLegal() {
    ObjectNode day = resolveNight(night(SIX), 4, 5, false, -1);
    ObjectNode move = engine.chooseLocal(day, 0, "稳健", 3);
    assertEquals(SPEAK, move.path("type").asText());
    assertFalse(move.has("message"));
    assertTrue(engine.legalActions(day, 0).contains(move));
    assertEquals(move, engine.chooseLocal(day, 0, "稳健", 3));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(day, 1, "稳健", 3));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(day, 6, "稳健", 3));
  }

  @ParameterizedTest
  @ValueSource(ints = {6, 8})
  @Timeout(120)
  void chooseLocal_AllSeats_PlaysToFinishWithinStepLimit(int players) {
    for (long seed = 0; seed < 6; seed++) {
      ObjectNode state = engine.initial(players, seed);
      int steps = 0;
      while (!state.path("finished").asBoolean() && steps < 600) {
        int seat = state.path("turn").asInt();
        List<ObjectNode> legal = engine.legalActions(state, seat);
        assertFalse(legal.isEmpty(), "席位 " + seat + " 没有合法动作");
        ObjectNode move = engine.chooseLocal(state, seat, seed % 2 == 0 ? "稳健" : "激进", (int) seed % 5 + 1);
        assertTrue(legal.contains(move));
        assertEquals(move, engine.chooseLocal(state, seat, seed % 2 == 0 ? "稳健" : "激进", (int) seed % 5 + 1));
        ObjectNode before = state.deepCopy();
        ObjectNode intentBefore = move.deepCopy();
        ObjectNode next = engine.apply(state, seat, move);
        assertEquals(before, state);
        assertEquals(intentBefore, move);
        assertEquals(next.path("phase").asText(), next.path("werewolf").path("phase").asText());
        assertTrue(next.path("werewolf").path("chat").size() <= 120);
        for (int viewer = 0; viewer < players; viewer++) {
          assertFalse(engine.view(next, viewer).has("private"));
        }
        state = next;
        steps++;
      }
      assertTrue(state.path("finished").asBoolean(), "种子 " + seed + " 超出步骤上限");
      assertTrue(state.path("winner").asInt() >= 0 && state.path("winner").asInt() < players);
      assertTrue(engine.legalActions(state, state.path("turn").asInt()).isEmpty());
      ObjectNode finished = state;
      assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(finished, 0, "稳健", 3));
    }
  }

  private ObjectNode night(String... roles) {
    ObjectNode state = engine.initial(roles.length, 1);
    ArrayNode array = (ArrayNode) state.path("private").path("roles");
    array.removeAll();
    for (String role : roles) {
      array.add(role);
    }
    ((ObjectNode) state.path("werewolf")).put("step", "WOLF");
    state.put("turn", firstSeat(state, "WOLF"));
    return state;
  }

  /** 推进到女巫子阶段：狼人袭击四号，预言家查验五号。 */
  private ObjectNode witchTurn() {
    ObjectNode state = night(SIX);
    state = step(state, action(NIGHT).put("targetSeat", 4));
    return step(state, action(NIGHT).put("targetSeat", 5));
  }

  private ObjectNode resolveNight(
      ObjectNode state, int wolfTarget, int seerTarget, boolean save, int poisonTarget) {
    state = step(state, action(NIGHT).put("targetSeat", wolfTarget));
    if ("SEER".equals(state.path("werewolf").path("step").asText())) {
      state = step(state, action(NIGHT).put("targetSeat", seerTarget));
    }
    if ("WITCH".equals(state.path("werewolf").path("step").asText())) {
      ObjectNode witch = action(NIGHT).put("save", save);
      if (poisonTarget >= 0) {
        witch.put("poisonTarget", poisonTarget);
      }
      state = step(state, witch);
    }
    return state;
  }

  private ObjectNode finishDiscussion(ObjectNode state) {
    while ("DISCUSSION".equals(state.path("werewolf").path("phase").asText())) {
      state = step(state, action(SPEAK));
    }
    return state;
  }

  private ObjectNode voteAll(ObjectNode state, int[] votes) {
    while ("VOTE".equals(state.path("werewolf").path("phase").asText())) {
      state = step(state, action(VOTE).put("targetSeat", votes[state.path("turn").asInt()]));
    }
    return state;
  }

  private ObjectNode step(ObjectNode state, ObjectNode intent) {
    return engine.apply(state, state.path("turn").asInt(), intent);
  }

  private static void kill(ObjectNode state, int seat) {
    ObjectNode view = (ObjectNode) state.path("werewolf");
    ((ArrayNode) view.path("alive")).set(seat, JsonNodeFactory.instance.booleanNode(false));
    ((ObjectNode) view.path("players").path(seat))
        .put("alive", false)
        .put("role", state.path("private").path("roles").path(seat).asText());
  }

  private static void setSuspicion(ObjectNode state, int seat, int value) {
    ((ArrayNode) state.path("private").path("suspicion"))
        .set(seat, JsonNodeFactory.instance.numberNode(value));
  }

  private static ObjectNode object() {
    return JsonNodeFactory.instance.objectNode();
  }

  private static int firstSeat(ObjectNode state, String role) {
    JsonNode roles = state.path("private").path("roles");
    for (int seat = 0; seat < roles.size(); seat++) {
      if (role.equals(roles.path(seat).asText())) {
        return seat;
      }
    }
    return -1;
  }

  private static String role(ObjectNode state, int seat) {
    return state.path("private").path("roles").path(seat).asText();
  }

  private static Map<String, Integer> roleCounts(ObjectNode state) {
    Map<String, Integer> counts = new TreeMap<>();
    state.path("private").path("roles").forEach(role -> counts.merge(role.asText(), 1, Integer::sum));
    return counts;
  }

  private static List<String> chatTexts(ObjectNode state) {
    List<String> result = new ArrayList<>();
    state.path("werewolf").path("chat").forEach(message -> result.add(message.path("text").asText()));
    return result;
  }

  private static JsonNode lastChat(ObjectNode state) {
    ArrayNode chat = (ArrayNode) state.path("werewolf").path("chat");
    return chat.path(chat.size() - 1);
  }

  private static Set<String> fieldNames(ObjectNode node) {
    Set<String> result = new HashSet<>();
    node.fieldNames().forEachRemaining(result::add);
    return result;
  }
}
