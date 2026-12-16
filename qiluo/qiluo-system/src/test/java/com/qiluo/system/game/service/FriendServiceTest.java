package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.FriendTarget;
import com.qiluo.system.game.mapper.FriendMapper;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 好友服务状态机：内存替身覆盖正常/边界/异常三路径；不连 MySQL/Redis、不启动 Spring。 */
class FriendServiceTest {
  private FriendFixture fx;

  @BeforeEach
  void setup() {
    fx = new FriendFixture();
  }

  @Test
  void Search_NicknameAndNumericId_ExactFirstAndExcludeSelfUnavailable() {
    fx.user(1, "甲");
    fx.user(2, "棋王1024");
    fx.user(1024, "小满");
    fx.user(3, "棋王阿七");
    fx.user(4, "停用棋王");
    fx.disable(4);
    fx.user(5, "删除棋王");
    fx.markDeleted(5);
    ObjectNode result = fx.service.search(1, "1024");
    assertEquals(2, result.path("items").size());
    assertEquals(1024L, result.path("items").get(0).path("userId").asLong());
    assertEquals("小满", result.path("items").get(0).path("nickName").asText());
    assertEquals("NONE", result.path("items").get(0).path("relation").asText());
    assertEquals(2L, result.path("items").get(1).path("userId").asLong());
    assertFalse(result.path("truncated").asBoolean());
    assertEquals(Set.of("userId", "nickName", "avatar", "relation"),
        fields(result.path("items").get(0)));
    assertEquals(2, fx.service.search(1, "棋王").path("items").size());
    assertEquals(0, fx.service.search(1, "甲").path("items").size());
  }

  @Test
  void Search_WildcardsAndBang_EscapedAsLiterals() {
    fx.user(1, "甲");
    fx.user(2, "胜率%100");
    fx.user(3, "普通玩家");
    fx.user(4, "下划线_测试");
    ObjectNode percent = fx.service.search(1, "%");
    assertEquals(1, percent.path("items").size());
    assertEquals(2L, percent.path("items").get(0).path("userId").asLong());
    ObjectNode underscore = fx.service.search(1, "_");
    assertEquals(1, underscore.path("items").size());
    assertEquals(4L, underscore.path("items").get(0).path("userId").asLong());
    assertEquals(0, fx.service.search(1, "!").path("items").size());
  }

  @Test
  void Search_TruncatedAt20_AndLongDigitsFallBackToNickname() {
    fx.user(1, "甲");
    for (int i = 0; i < 25; i++) {
      fx.user(100 + i, "批量玩家" + i);
    }
    ObjectNode result = fx.service.search(1, "批量");
    assertTrue(result.path("truncated").asBoolean());
    assertEquals(20, result.path("items").size());
    assertEquals(100L, result.path("items").get(0).path("userId").asLong());
    assertEquals(119L, result.path("items").get(19).path("userId").asLong());
    fx.user(2, "溢出用户99999999999999999999");
    ObjectNode overflow = fx.service.search(1, "99999999999999999999");
    assertEquals(1, overflow.path("items").size());
    assertEquals(2L, overflow.path("items").get(0).path("userId").asLong());
    assertFalse(overflow.path("truncated").asBoolean());
  }

  @Test
  void Search_BlankOrOverLongKeyword_Rejected400() {
    GameException blank = assertThrows(GameException.class, () -> fx.service.search(1, "   "));
    assertEquals(400, blank.getCode());
    assertEquals("请输入昵称或用户ID", blank.getMessage());
    GameException missing = assertThrows(GameException.class, () -> fx.service.search(1, null));
    assertEquals(400, missing.getCode());
    GameException overLong = assertThrows(GameException.class,
        () -> fx.service.search(1, "a".repeat(65)));
    assertEquals(400, overLong.getCode());
    assertEquals("搜索关键词过长", overLong.getMessage());
    assertEquals(0, fx.service.search(1, "a".repeat(64)).path("items").size());
  }

  @Test
  void Search_RelationPriority_FriendThenOutgoingThenIncoming() {
    fx.user(1, "甲");
    fx.user(2, "测试玩家二");
    fx.user(3, "测试玩家三");
    fx.user(4, "测试玩家四");
    fx.user(5, "测试玩家五");
    fx.beFriends(1, 2);
    fx.request(1, 3);
    fx.request(4, 1);
    ObjectNode result = fx.service.search(1, "测试玩家");
    assertEquals("FRIEND", relationOf(result, 2));
    assertEquals("OUTGOING", relationOf(result, 3));
    assertEquals("INCOMING", relationOf(result, 4));
    assertEquals("NONE", relationOf(result, 5));
  }

  @Test
  void Request_ThenAccept_BothSidesFriendAndRemoveRequests() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    ObjectNode sent = fx.service.request(1, new FriendTarget(2L));
    assertEquals(Set.of("friends", "incoming", "outgoing", "invites", "sentInvites", "summary"),
        fields(sent));
    assertEquals(1, sent.path("outgoing").size());
    assertEquals(Set.of("userId", "nickName", "avatar", "createdAt"),
        fields(sent.path("outgoing").get(0)));
    assertEquals(1, sent.path("summary").path("pending").asInt());
    assertEquals(0, sent.path("summary").path("incomingRequests").asInt());
    ObjectNode forReceiver = fx.service.overview(2);
    assertEquals(1, forReceiver.path("incoming").size());
    assertEquals(1L, forReceiver.path("incoming").get(0).path("userId").asLong());
    assertEquals(1, forReceiver.path("summary").path("incomingRequests").asInt());
    ObjectNode accepted = fx.service.accept(2, 1);
    assertEquals(1, accepted.path("friends").size());
    assertEquals(1L, accepted.path("friends").get(0).path("userId").asLong());
    assertEquals("IDLE", accepted.path("friends").get(0).path("presence").asText());
    assertEquals("avatar-1", accepted.path("friends").get(0).path("avatar").asText());
    assertEquals(Set.of("userId", "nickName", "avatar", "createdAt", "presence"),
        fields(accepted.path("friends").get(0)));
    assertEquals(0, accepted.path("summary").path("incomingRequests").asInt());
    ObjectNode requesterView = fx.service.overview(1);
    assertEquals(1, requesterView.path("friends").size());
    assertEquals(2L, requesterView.path("friends").get(0).path("userId").asLong());
    assertEquals(0, requesterView.path("outgoing").size());
    assertEquals(0, requesterView.path("summary").path("pending").asInt());
    assertEquals(Set.of("incomingRequests", "invites", "pending"),
        fields(requesterView.path("summary")));
  }

  @Test
  void Request_SelfUnavailableOrAlreadyFriend_Rejected() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
    fx.disable(3);
    GameException self = assertThrows(GameException.class,
        () -> fx.service.request(1, new FriendTarget(1L)));
    assertEquals(400, self.getCode());
    assertEquals("不能添加自己为好友", self.getMessage());
    GameException missing = assertThrows(GameException.class,
        () -> fx.service.request(1, new FriendTarget(999L)));
    assertEquals(404, missing.getCode());
    assertEquals("玩家不存在或不可用", missing.getMessage());
    GameException disabledTarget = assertThrows(GameException.class,
        () -> fx.service.request(1, new FriendTarget(3L)));
    assertEquals(404, disabledTarget.getCode());
    assertEquals("玩家不存在或不可用", disabledTarget.getMessage());
    fx.beFriends(1, 2);
    GameException friends = assertThrows(GameException.class,
        () -> fx.service.request(1, new FriendTarget(2L)));
    assertEquals(409, friends.getCode());
    assertEquals("你们已经是好友", friends.getMessage());
  }

  @Test
  void Request_SameDirectionTwice_IdempotentSinglePending() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.service.request(1, new FriendTarget(2L));
    ObjectNode again = fx.service.request(1, new FriendTarget(2L));
    assertEquals(1, again.path("outgoing").size());
    assertEquals(1, fx.requestCount());
  }

  @Test
  void Request_ReversePending_Conflict409() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.service.request(1, new FriendTarget(2L));
    GameException reverse = assertThrows(GameException.class,
        () -> fx.service.request(2, new FriendTarget(1L)));
    assertEquals(409, reverse.getCode());
    assertEquals("对方已向你发出申请，请在申请列表处理", reverse.getMessage());
    assertEquals(0, fx.service.overview(2).path("outgoing").size());
    assertEquals(1, fx.requestCount());
  }

  @Test
  void Accept_DuplicateOrSecondCall_IdempotentOr404() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
    fx.user(4, "丁");
    fx.request(1, 2);
    fx.beFriends(1, 2);
    ObjectNode idempotent = fx.service.accept(2, 1);
    assertEquals(1, idempotent.path("friends").size());
    assertEquals(0, fx.requestCount());
    fx.service.request(3, new FriendTarget(4L));
    fx.service.accept(4, 3);
    GameException second = assertThrows(GameException.class, () -> fx.service.accept(4, 3));
    assertEquals(404, second.getCode());
    assertEquals("申请不存在或已处理", second.getMessage());
  }

  @Test
  void RejectAndCancel_ThenMissing_Returns404() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.service.request(1, new FriendTarget(2L));
    fx.service.reject(2, 1);
    assertEquals(0, fx.requestCount());
    GameException rejectAgain = assertThrows(GameException.class,
        () -> fx.service.reject(2, 1));
    assertEquals(404, rejectAgain.getCode());
    assertEquals("申请不存在或已处理", rejectAgain.getMessage());
    fx.service.request(1, new FriendTarget(2L));
    fx.service.cancel(1, 2);
    assertEquals(0, fx.requestCount());
    GameException cancelAgain = assertThrows(GameException.class,
        () -> fx.service.cancel(1, 2));
    assertEquals(404, cancelAgain.getCode());
    assertEquals("申请不存在或已处理", cancelAgain.getMessage());
    GameException acceptAfterCancel = assertThrows(GameException.class,
        () -> fx.service.accept(2, 1));
    assertEquals(404, acceptAfterCancel.getCode());
    assertEquals("申请不存在或已处理", acceptAfterCancel.getMessage());
  }

  @Test
  void UnavailableAccounts_HiddenFromListsAndCleanedOnAccept() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
    fx.beFriends(1, 2);
    fx.disable(2);
    fx.request(3, 1);
    fx.disable(3);
    ObjectNode overview = fx.service.overview(1);
    assertEquals(0, overview.path("friends").size());
    assertEquals(0, overview.path("incoming").size());
    assertEquals(0, overview.path("summary").path("incomingRequests").asInt());
    fx.user(4, "丁");
    fx.disable(4);
    GameException disabled = assertThrows(GameException.class,
        () -> fx.service.request(1, new FriendTarget(4L)));
    assertEquals(404, disabled.getCode());
    assertEquals("玩家不存在或不可用", disabled.getMessage());

    fx.request(2, 1);
    fx.request(1, 2);
    GameException accept = assertThrows(GameException.class, () -> fx.service.accept(1, 2));
    assertEquals(404, accept.getCode());
    assertEquals("玩家不存在或不可用", accept.getMessage());
    // 1↔2 双向遗留申请已清理，只剩停用账号 3→1 的遗留申请等待 reject 清理。
    assertEquals(1, fx.requestCount());
    fx.request(3, 1);
    GameException reject = assertThrows(GameException.class, () -> fx.service.reject(1, 3));
    assertEquals(404, reject.getCode());
    assertEquals("申请不存在或已处理", reject.getMessage());
    assertEquals(0, fx.requestCount());
  }

  @Test
  void DeleteFriend_CleansRelationsRequestsInvites_AndIsIdempotent() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.beFriends(1, 2);
    fx.lobby.room("r1", "482916", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.service.invite(1, "r1", new FriendTarget(2L));
    assertEquals(1, fx.service.overview(2).path("invites").size());
    fx.request(1, 2);
    ObjectNode after = fx.service.delete(1, 2);
    assertEquals(0, after.path("friends").size());
    assertEquals(0, fx.inviteRows.size());
    assertEquals(0, fx.requestCount());
    assertEquals(0, fx.service.overview(2).path("sentInvites").size());
    assertEquals(0, fx.service.overview(2).path("summary").path("invites").asInt());
    ObjectNode again = fx.service.delete(1, 2);
    assertEquals(0, again.path("friends").size());
    assertNotNull(fx.lobby.memberOf(1));
    assertEquals(1, fx.lobby.memberCount("r1"));
  }

  @Test
  void Accept_FriendLimit200_RejectsOnEitherSide() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    LocalDateTime now = LocalDateTime.now(fx.lobby.clock);
    for (int i = 1000; i < 1200; i++) {
      fx.beFriends(2, i, now);
    }
    fx.request(1, 2);
    GameException receiverFull = assertThrows(GameException.class,
        () -> fx.service.accept(2, 1));
    assertEquals(409, receiverFull.getCode());
    assertEquals("好友数量已达上限", receiverFull.getMessage());
    fx.user(3, "丙");
    fx.user(4, "丁");
    for (int i = 2000; i < 2200; i++) {
      fx.beFriends(3, i, now);
    }
    fx.request(3, 4);
    GameException requesterFull = assertThrows(GameException.class,
        () -> fx.service.accept(4, 3));
    assertEquals(409, requesterFull.getCode());
    assertEquals("好友数量已达上限", requesterFull.getMessage());
  }

  @Test
  void Request_PendingLimit100_RejectsSenderAndReceiverOverflow() {
    fx.user(1, "甲");
    for (int i = 2; i <= 101; i++) {
      fx.user(i, "玩家" + i);
      fx.request(i, 1);
    }
    fx.user(102, "玩家102");
    GameException inboxFull = assertThrows(GameException.class,
        () -> fx.service.request(102, new FriendTarget(1L)));
    assertEquals(409, inboxFull.getCode());
    assertEquals("待处理申请已达上限", inboxFull.getMessage());

    fx.user(200, "甲二");
    for (int i = 201; i <= 300; i++) {
      fx.user(i, "目标" + i);
      fx.request(200, i);
    }
    fx.user(301, "目标301");
    GameException outboxFull = assertThrows(GameException.class,
        () -> fx.service.request(200, new FriendTarget(301L)));
    assertEquals(409, outboxFull.getCode());
    assertEquals("待处理申请已达上限", outboxFull.getMessage());
  }

  @Test
  void Invite_PendingLimit100_RejectsSenderOverflow() {
    fx.user(1, "房主");
    fx.lobby.room("r1", "482916", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    for (int i = 2; i <= 101; i++) {
      fx.user(i, "好友" + i);
      fx.beFriends(1, i);
      fx.service.invite(1, "r1", new FriendTarget((long) i));
    }
    assertEquals(100, fx.inviteRows.size());
    fx.user(102, "好友102");
    fx.beFriends(1, 102);
    GameException limit = assertThrows(GameException.class,
        () -> fx.service.invite(1, "r1", new FriendTarget(102L)));
    assertEquals(409, limit.getCode());
    assertEquals("待处理邀请已达上限", limit.getMessage());
    assertEquals(100, fx.inviteRows.size());
  }

  @Test
  void Presence_PriorityAndThresholds() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.beFriends(1, 2);
    fx.lobby.room("r1", "482916", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.lobby.join("r1", 2, 2, false);
    assertEquals("IN_ROOM", presenceOf(1, 2));
    fx.lobby.queue(2, "GOMOKU", 2, 1200, false);
    assertEquals("IN_QUEUE", presenceOf(1, 2));
    fx.inMulti(2);
    assertEquals("IN_MATCH", presenceOf(1, 2));
    fx.lobby.clock.advance(3600);
    assertEquals("IN_MATCH", presenceOf(1, 2));
    fx.lobby.clock.advance(24L * 3600);
    assertEquals("IDLE", presenceOf(1, 2));
  }

  @Test
  void Invite_ValidationErrors_SelfNonMemberNonFriendDisabledStartedFullInRoom() {
    fx.user(1, "房主甲");
    fx.user(2, "好友乙");
    fx.user(4, "路人丁");
    fx.user(5, "成员戊");
    fx.user(6, "停用好友");
    fx.beFriends(1, 2);
    fx.beFriends(1, 5);
    fx.beFriends(1, 6);
    fx.disable(6);
    fx.lobby.room("r1", "482916", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);

    assertCode(400, "不能邀请自己",
        () -> fx.service.invite(1, "r1", new FriendTarget(1L)));
    assertCode(404, "房间不存在",
        () -> fx.service.invite(2, "r1", new FriendTarget(1L)));
    assertCode(404, "房间不存在",
        () -> fx.service.invite(1, "ghost", new FriendTarget(2L)));
    assertCode(404, "玩家不存在或不可用",
        () -> fx.service.invite(1, "r1", new FriendTarget(6L)));
    assertCode(400, "只能邀请好友",
        () -> fx.service.invite(1, "r1", new FriendTarget(4L)));
    assertEquals(0, fx.inviteRows.size());

    fx.lobby.join("r1", 5, 2, false);
    assertCode(409, "对方已在房间中",
        () -> fx.service.invite(1, "r1", new FriendTarget(5L)));

    fx.lobby.room("r2", "222222", "GOMOKU", 2, "PRIVATE", 1);
    fx.lobby.join("r2", 1, 1, true);
    fx.lobby.join("r2", 9, 2, true);
    assertCode(409, "房间已满",
        () -> fx.service.invite(1, "r2", new FriendTarget(2L)));

    fx.lobby.room("r3", "333333", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.rooms.get("r3").status = "COUNTDOWN";
    fx.lobby.join("r3", 1, 1, true);
    assertCode(409, "房间已开始，无法邀请",
        () -> fx.service.invite(1, "r3", new FriendTarget(2L)));
    fx.lobby.rooms.get("r3").status = "PLAYING";
    assertCode(409, "房间已开始，无法邀请",
        () -> fx.service.invite(1, "r3", new FriendTarget(2L)));
    assertEquals(0, fx.inviteRows.size());
  }

  @Test
  void Invite_Success_IdempotentAndDoesNotOverwriteInviter() {
    fx.user(1, "房主甲");
    fx.user(2, "好友乙");
    fx.user(5, "成员戊");
    fx.beFriends(1, 2);
    fx.beFriends(5, 2);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.lobby.join("r1", 5, 2, false);
    ObjectNode sent = fx.service.invite(1, "r1", new FriendTarget(2L));
    assertEquals(1, sent.path("sentInvites").size());
    JsonNode sentRow = sent.path("sentInvites").get(0);
    assertEquals(Set.of("roomId", "roomCode", "toUserId", "toNickName", "toAvatar", "createdAt"),
        fields(sentRow));
    assertEquals("r1", sentRow.path("roomId").asText());
    assertEquals("012345", sentRow.path("roomCode").asText());
    assertEquals(2L, sentRow.path("toUserId").asLong());
    assertEquals("好友乙", sentRow.path("toNickName").asText());
    assertEquals("avatar-2", sentRow.path("toAvatar").asText());

    ObjectNode received = fx.service.overview(2);
    assertEquals(1, received.path("invites").size());
    JsonNode inviteRow = received.path("invites").get(0);
    assertEquals(Set.of("roomId", "roomCode", "gameType", "gameName", "fromUserId",
        "fromNickName", "fromAvatar", "createdAt"), fields(inviteRow));
    assertEquals("r1", inviteRow.path("roomId").asText());
    assertEquals("012345", inviteRow.path("roomCode").asText());
    assertEquals("AEROPLANE", inviteRow.path("gameType").asText());
    assertEquals("飞行棋", inviteRow.path("gameName").asText());
    assertEquals(1L, inviteRow.path("fromUserId").asLong());
    assertEquals("房主甲", inviteRow.path("fromNickName").asText());
    assertEquals(1, received.path("summary").path("invites").asInt());

    ObjectNode again = fx.service.invite(1, "r1", new FriendTarget(2L));
    assertEquals(1, again.path("sentInvites").size());
    assertEquals(1, fx.inviteRows.size());
    ObjectNode otherMember = fx.service.invite(5, "r1", new FriendTarget(2L));
    assertEquals(0, otherMember.path("sentInvites").size());
    assertEquals(1, fx.inviteRows.size());
    assertEquals(1L, fx.inviteRows.get(0).fromUserId);
    assertEquals(1, fx.service.overview(1).path("sentInvites").size());
  }

  @Test
  void AcceptInvite_Success_JoinsRoomResetsReadyAndDeletesInvite() {
    fx.user(1, "房主甲");
    fx.user(2, "好友乙");
    fx.user(5, "成员戊");
    fx.user(8, "路人辛");
    fx.beFriends(1, 2);
    fx.beFriends(5, 2);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.lobby.join("r1", 5, 2, true);
    fx.service.invite(1, "r1", new FriendTarget(2L));
    ObjectNode view = fx.service.acceptInvite(2, "r1");
    assertEquals("r1", view.path("id").asText());
    assertEquals(3, view.path("mySeat").asInt());
    assertEquals(3, view.path("seatsFilled").asInt());
    assertFalse(view.path("myReady").asBoolean());
    assertEquals(Boolean.FALSE, fx.lobby.memberOf(5).ready);
    assertEquals(Boolean.TRUE, fx.lobby.memberOf(1).ready);
    assertEquals(3, fx.lobby.memberCount("r1"));
    assertEquals(0, fx.inviteRows.size());
    assertEquals(0, fx.service.overview(2).path("invites").size());
    assertEquals(0, fx.service.overview(2).path("summary").path("invites").asInt());
    assertCode(404, "邀请不存在或已失效", () -> fx.service.acceptInvite(8, "r1"));
  }

  @Test
  void AcceptInvite_BusyContext_Conflict409AndKeepsInvite() {
    fx.user(1, "房主甲");
    fx.user(2, "好友乙");
    fx.user(9, "房主丙");
    fx.beFriends(1, 2);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.service.invite(1, "r1", new FriendTarget(2L));

    fx.lobby.queue(2, "GOMOKU", 2, 1200, false);
    assertCode(409, "你正在匹配中", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(1, fx.inviteRows.size());

    fx.lobby.queues.remove(2L);
    fx.lobby.live.add(2L);
    assertCode(409, "你有一场联机对局正在进行", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(1, fx.inviteRows.size());

    fx.lobby.live.remove(2L);
    fx.lobby.room("r2", "654321", "GOMOKU", 2, "PRIVATE", 9);
    fx.lobby.join("r2", 9, 1, true);
    fx.lobby.join("r2", 2, 2, false);
    assertCode(409, "你已在房间 654321 中", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(1, fx.inviteRows.size());
  }

  @Test
  void AcceptInvite_AlreadyInRoom_IdempotentDeletesInvite() {
    fx.user(1, "房主甲");
    fx.user(2, "好友乙");
    fx.beFriends(1, 2);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.lobby.join("r1", 2, 2, true);
    fx.invite("r1", 1, 2);
    ObjectNode view = fx.service.acceptInvite(2, "r1");
    assertEquals(2, view.path("mySeat").asInt());
    assertEquals(2, fx.lobby.memberCount("r1"));
    assertEquals(0, fx.inviteRows.size());
    assertCode(404, "邀请不存在或已失效", () -> fx.service.acceptInvite(2, "r1"));
  }

  @Test
  void AcceptInvite_InvalidInvites_CleanupAndReturnReason() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.beFriends(1, 2);
    fx.invite("ghost", 1, 2);
    assertCode(404, "房间不存在", () -> fx.service.acceptInvite(2, "ghost"));
    assertEquals(0, fx.inviteRows.size());

    fx.lobby.room("r1", "482916", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.friendRows.clear();
    fx.invite("r1", 1, 2);
    assertCode(409, "邀请已失效", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(0, fx.inviteRows.size());
    assertCode(404, "邀请不存在或已失效", () -> fx.service.acceptInvite(2, "r1"));

    fx.beFriends(1, 2);
    fx.disable(1);
    fx.invite("r1", 1, 2);
    assertCode(409, "邀请已失效", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(0, fx.inviteRows.size());
    fx.sysUsers.get(1L).status = "0";

    fx.lobby.rooms.get("r1").status = "COUNTDOWN";
    fx.invite("r1", 1, 2);
    assertCode(409, "这间房间已经开局", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(0, fx.inviteRows.size());

    fx.lobby.rooms.get("r1").status = "WAITING";
    fx.lobby.join("r1", 9, 2, true);
    fx.lobby.join("r1", 10, 3, true);
    fx.lobby.join("r1", 11, 4, true);
    fx.invite("r1", 1, 2);
    assertCode(409, "房间已满", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(0, fx.inviteRows.size());
  }

  @Test
  void RejectInvite_ValidDeletesAndInvalidCleansWith404() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.beFriends(1, 2);
    fx.lobby.room("r1", "482916", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.service.invite(1, "r1", new FriendTarget(2L));
    ObjectNode result = fx.service.rejectInvite(2, "r1");
    assertEquals(0, result.path("invites").size());
    assertEquals(0, fx.inviteRows.size());
    assertCode(404, "邀请不存在或已失效", () -> fx.service.rejectInvite(2, "r1"));

    fx.invite("r1", 1, 2);
    fx.lobby.rooms.get("r1").status = "COUNTDOWN";
    assertCode(404, "邀请不存在或已失效", () -> fx.service.rejectInvite(2, "r1"));
    assertEquals(0, fx.inviteRows.size());
  }

  @Test
  void CancelInvite_OnlyInviterOrHost_Others404() {
    fx.user(1, "房主甲");
    fx.user(5, "成员戊");
    fx.user(2, "好友乙");
    fx.user(6, "路人己");
    fx.beFriends(1, 2);
    fx.beFriends(5, 2);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.lobby.join("r1", 5, 2, true);
    fx.service.invite(1, "r1", new FriendTarget(2L));
    assertCode(404, "邀请不存在或已失效", () -> fx.service.cancelInvite(5, "r1", 2));
    assertCode(404, "邀请不存在或已失效", () -> fx.service.cancelInvite(6, "r1", 2));
    assertEquals(1, fx.inviteRows.size());

    ObjectNode cancelled = fx.service.cancelInvite(1, "r1", 2);
    assertEquals(0, cancelled.path("sentInvites").size());
    assertEquals(0, fx.inviteRows.size());
    assertCode(404, "邀请不存在或已失效", () -> fx.service.cancelInvite(1, "r1", 2));

    fx.service.invite(5, "r1", new FriendTarget(2L));
    ObjectNode hostCancelled = fx.service.cancelInvite(1, "r1", 2);
    assertEquals(0, hostCancelled.path("sentInvites").size());
    assertEquals(0, fx.inviteRows.size());
    assertEquals(0, fx.service.overview(2).path("invites").size());
  }

  @Test
  void Summary_RedDotCountsValidRequestsAndInvitesOnly() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
    fx.user(4, "丁");
    fx.request(2, 1);
    fx.request(4, 2);
    fx.beFriends(1, 3);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 3);
    fx.lobby.join("r1", 3, 1, true);
    fx.service.invite(3, "r1", new FriendTarget(1L));
    fx.service.request(1, new FriendTarget(4L));
    ObjectNode summary = fx.service.summary(1);
    assertEquals(1, summary.path("incomingRequests").asInt());
    assertEquals(1, summary.path("invites").asInt());
    assertEquals(1, summary.path("pending").asInt());
  }

  @Test
  void Accept_NoRequest_Uniform404_RegardlessOfRequesterAccountState() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
    fx.disable(3);
    fx.user(4, "丁");
    fx.user(5, "戊");
    fx.markDeleted(5);
    // 反向申请（我→对方）不算收到的申请；正常/停用/删除/不存在账号无申请时文案必须一致。
    fx.request(1, 2);
    assertCode(404, "申请不存在或已处理", () -> fx.service.accept(1, 2));
    assertCode(404, "申请不存在或已处理", () -> fx.service.accept(1, 3));
    assertCode(404, "申请不存在或已处理", () -> fx.service.accept(1, 5));
    assertCode(404, "申请不存在或已处理", () -> fx.service.accept(1, 999));
    assertCode(404, "申请不存在或已处理", () -> fx.service.accept(1, 0));
    assertCode(404, "申请不存在或已处理", () -> fx.service.accept(1, -3));
    // 存在申请但对方账号已物理不存在：清理残留申请后仍返回 404「玩家不存在或不可用」。
    fx.request(4, 1);
    fx.remove(4);
    assertCode(404, "玩家不存在或不可用", () -> fx.service.accept(1, 4));
    assertEquals(1, fx.requestCount());
    assertEquals(0, fx.service.overview(1).path("incoming").size());
  }

  @Test
  void Invite_NonFriend_Uniform400_AndUnavailableFriend404() {
    fx.user(1, "房主甲");
    fx.user(2, "路人乙");
    fx.user(3, "停用路人");
    fx.disable(3);
    fx.user(4, "删除路人");
    fx.markDeleted(4);
    fx.user(6, "停用好友");
    fx.beFriends(1, 6);
    fx.disable(6);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    // 非好友（正常/停用/删除/不存在/非正 id）统一 400「只能邀请好友」，不泄露账号状态。
    assertCode(400, "只能邀请好友", () -> fx.service.invite(1, "r1", new FriendTarget(2L)));
    assertCode(400, "只能邀请好友", () -> fx.service.invite(1, "r1", new FriendTarget(3L)));
    assertCode(400, "只能邀请好友", () -> fx.service.invite(1, "r1", new FriendTarget(4L)));
    assertCode(400, "只能邀请好友", () -> fx.service.invite(1, "r1", new FriendTarget(999L)));
    assertCode(400, "只能邀请好友", () -> fx.service.invite(1, "r1", new FriendTarget(0L)));
    // 仍是好友但账号停用：好友校验通过后才暴露账号不可用。
    assertCode(404, "玩家不存在或不可用", () -> fx.service.invite(1, "r1", new FriendTarget(6L)));
    assertEquals(0, fx.inviteRows.size());
  }

  @Test
  void Invite_CleansOwnStaleInvites_KeepsOthersAndToleratesCleanupFailure() {
    fx.user(1, "房主甲");
    fx.user(2, "好友乙");
    fx.user(3, "好友丙");
    fx.user(5, "成员戊");
    fx.user(6, "好友己");
    fx.beFriends(1, 2);
    fx.beFriends(1, 3);
    fx.beFriends(5, 3);
    fx.beFriends(5, 6);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.lobby.join("r1", 5, 2, true);
    // a. 邀请人 1 自己的失效邀请：已开局房间与已删除房间的孤儿行。
    fx.lobby.room("r2", "222222", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.rooms.get("r2").status = "PLAYING";
    fx.invite("r2", 1, 2);
    fx.invite("ghost", 1, 2);
    // 删好友后失效但房间仍 WAITING：不再由清理语句处理，靠读谓词过滤与 accept/reject 惰性清理。
    fx.invite("r1", 1, 2);
    fx.friendRows.get(1L).remove(2L);
    fx.friendRows.get(2L).remove(1L);
    // b. 其他成员 5 的失效邀请（房间 PLAYING / 房间已删）必须保留，不被 1 的清理波及。
    fx.lobby.room("r3", "333333", "AEROPLANE", 4, "PRIVATE", 5);
    fx.lobby.rooms.get("r3").status = "PLAYING";
    fx.invite("r3", 5, 3);
    fx.invite("ghost2", 5, 6);
    assertEquals(5, fx.inviteRows.size());

    fx.service.invite(1, "r1", new FriendTarget(3L));
    assertEquals(1, fx.staleCleanupCalls);
    assertFalse(fx.staleCleanupInTx);
    // 只删了 1 发出的 r2、ghost 两条失效行；5 的两条行与 1 的 r1→2 行保留，新邀请 r1→3 已落库。
    assertEquals(4, fx.inviteRows.size());
    assertTrue(fx.inviteRows.stream().anyMatch(row -> row.roomId.equals("r1")
        && row.fromUserId == 1 && row.toUserId == 3));
    assertTrue(fx.inviteRows.stream().anyMatch(row -> row.roomId.equals("r1")
        && row.fromUserId == 1 && row.toUserId == 2));
    assertTrue(fx.inviteRows.stream().anyMatch(row -> row.roomId.equals("r3")
        && row.fromUserId == 5 && row.toUserId == 3));
    assertTrue(fx.inviteRows.stream().anyMatch(row -> row.roomId.equals("ghost2")
        && row.fromUserId == 5 && row.toUserId == 6));

    // 已有有效邀请不被覆盖（幂等），重复邀请不产生新行。
    ObjectNode again = fx.service.invite(1, "r1", new FriendTarget(3L));
    assertEquals(1, again.path("sentInvites").size());
    assertEquals(4, fx.inviteRows.size());

    // c. 清理抛异常为 best-effort：本次邀请仍成功并落库，状态码不变。
    fx.failStaleCleanup = true;
    ObjectNode ok = fx.service.invite(5, "r1", new FriendTarget(6L));
    assertEquals(1, ok.path("sentInvites").size());
    assertEquals(6L, ok.path("sentInvites").get(0).path("toUserId").asLong());
    assertEquals(5, fx.inviteRows.size());
  }

  @Test
  void AcceptInvite_SecondAcceptAfterSuccess_404AndNoDuplicateSeat() {
    fx.user(1, "房主甲");
    fx.user(2, "好友乙");
    fx.beFriends(1, 2);
    fx.lobby.room("r1", "012345", "AEROPLANE", 4, "PRIVATE", 1);
    fx.lobby.join("r1", 1, 1, true);
    fx.service.invite(1, "r1", new FriendTarget(2L));
    ObjectNode first = fx.service.acceptInvite(2, "r1");
    assertEquals(2, first.path("mySeat").asInt());
    assertEquals(2, fx.lobby.memberCount("r1"));
    assertEquals(0, fx.inviteRows.size());
    // 双击/重复接受：邀请已在首个事务内删除，第二次一致 404 且不重复占座。
    assertCode(404, "邀请不存在或已失效", () -> fx.service.acceptInvite(2, "r1"));
    assertEquals(2, fx.lobby.memberCount("r1"));
  }

  @Test
  void MissingAccountIds_DoNotLockAbsentRows_AndDeleteStaysIdempotent() {
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.beFriends(1, 2);
    assertCode(404, "玩家不存在或不可用", () -> fx.service.request(1, new FriendTarget(999L)));
    assertCode(404, "申请不存在或已处理", () -> fx.service.reject(1, 999L));
    assertCode(404, "申请不存在或已处理", () -> fx.service.cancel(1, 999L));
    assertCode(404, "邀请不存在或已失效", () -> fx.service.cancelInvite(1, "r1", 999L));
    assertCode(404, "申请不存在或已处理", () -> fx.service.accept(1, 999L));
    ObjectNode missing = fx.service.delete(1, 999L);
    assertEquals(1, missing.path("friends").size());
    ObjectNode self = fx.service.delete(1, 1L);
    assertEquals(1, self.path("friends").size());
    assertEquals(1, fx.service.delete(1, -5L).path("friends").size());
    verify(fx.mapper, never()).lockUser(999L);
    verify(fx.mapper, never()).lockUser(-5L);
    // 正常好友删除仍生效。
    ObjectNode removed = fx.service.delete(1, 2L);
    assertEquals(0, removed.path("friends").size());
  }

  @Test
  void FriendMapperXml_AllStatementsResolve_AndKeepNoForbiddenSql() throws Exception {
    String resource = "mapper/game/FriendMapper.xml";
    Configuration configuration = new Configuration();
    try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
      assertNotNull(input);
      new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();
    }
    String prefix = FriendMapper.class.getName() + ".";
    for (Method method : FriendMapper.class.getDeclaredMethods()) {
      assertTrue(configuration.hasStatement(prefix + method.getName()), method.getName());
    }
    String xml;
    try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
      xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
    assertFalse(xml.contains("${"));
    assertFalse(xml.contains("NOW()"));
    assertFalse(xml.contains("CURDATE"));
    assertFalse(xml.contains("CURRENT_DATE"));
    assertFalse(xml.contains("SELECT *"));

    BoundSql lock = configuration.getMappedStatement(prefix + "lockUser")
        .getBoundSql(Map.of("userId", 7L));
    assertTrue(lock.getSql().replaceAll("\\s+", " ").trim().endsWith("FOR UPDATE"));
    BoundSql search = configuration.getMappedStatement(prefix + "searchPlayers")
        .getBoundSql(Map.of("me", 7L, "pattern", "x", "exactId", 2L));
    String searchSql = search.getSql().replaceAll("\\s+", " ").trim();
    assertTrue(searchSql.contains("ESCAPE '!'"));
    assertTrue(searchSql.contains("LIMIT 21"));
    String invites = configuration.getMappedStatement(prefix + "invites")
        .getBoundSql(Map.of("me", 7L)).getSql().replaceAll("\\s+", " ").trim();
    assertTrue(invites.contains("r.status='WAITING'"));
    assertTrue(invites.contains("LIMIT 100"));
    assertTrue(invites.contains("JOIN sys_user"));
    String presence = configuration.getMappedStatement(prefix + "presenceInMatch")
        .getBoundSql(Map.of("ids", java.util.List.of(1L, 2L), "since", LocalDateTime.now()))
        .getSql().replaceAll("\\s+", " ").trim();
    assertTrue(presence.contains("'$.arena'"));
    assertTrue(presence.contains("m.status='PLAYING'"));
    String lockInvite = configuration.getMappedStatement(prefix + "lockInvite")
        .getBoundSql(Map.of("roomId", "012345", "to", 7L))
        .getSql().replaceAll("\\s+", " ").trim();
    assertTrue(lockInvite.endsWith("FOR UPDATE"));
    assertTrue(lockInvite.contains("FROM game_room_invite"));
    String stale = configuration.getMappedStatement(prefix + "deleteStaleInvites")
        .getBoundSql(Map.of("owner", 7L))
        .getSql().replaceAll("\\s+", " ").trim();
    assertTrue(stale.startsWith("DELETE i FROM game_room_invite i"));
    assertTrue(stale.contains("LEFT JOIN game_room r ON r.id=i.room_id"));
    assertTrue(stale.contains("i.from_user_id=?"));
    assertTrue(stale.contains("r.id IS NULL OR r.status <> 'WAITING'"));
    assertFalse(stale.contains("sys_user"));
    assertFalse(stale.contains("game_friend"));
  }

  private String presenceOf(long viewer, long friendId) {
    for (JsonNode row : fx.service.overview(viewer).path("friends")) {
      if (row.path("userId").asLong() == friendId) {
        return row.path("presence").asText();
      }
    }
    throw new AssertionError("未找到好友行：" + friendId);
  }

  private static void assertCode(int code, String message, Runnable action) {
    GameException error = assertThrows(GameException.class, action::run);
    assertEquals(code, error.getCode());
    assertEquals(message, error.getMessage());
  }

  private static String relationOf(ObjectNode result, long userId) {
    for (JsonNode item : result.path("items")) {
      if (item.path("userId").asLong() == userId) {
        return item.path("relation").asText();
      }
    }
    throw new AssertionError("未找到搜索结果行：" + userId);
  }

  private static Set<String> fields(JsonNode node) {
    Set<String> names = new TreeSet<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }
}
