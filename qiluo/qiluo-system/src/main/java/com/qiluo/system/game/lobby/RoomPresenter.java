package com.qiluo.system.game.lobby;

import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Queue;
import com.qiluo.system.game.domain.LobbyRows.Room;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * 大厅响应投影：字段名、可空性与座位基严格按 {@code LobbyContracts} 的 DTO 表。
 *
 * <p>房间座位与 {@code game_room_member.seat_no} 同为 1 基；对局席位是引擎的 0 基，两者不换算。
 * 展示名只来自 {@code sys_user.nick_name}，不返回 userId、账号、邮箱或手机。
 */
public final class RoomPresenter {
  private RoomPresenter() {}

  /** 目录展示名；大厅侧不引用对局核心的目录实现，保持两模块零编译依赖。 */
  public static String gameName(String type) {
    return switch (type == null ? "" : type) {
      case "GOMOKU" -> "五子棋";
      case "DOUDIZHU" -> "斗地主";
      case "AEROPLANE" -> "飞行棋";
      case "MONOPOLY" -> "大富翁";
      case "XIANGQI" -> "中国象棋";
      case "GO" -> "围棋";
      case "CHECKERS" -> "跳棋";
      case "WEREWOLF" -> "AI 狼人杀";
      case "ADVENTURE" -> "文字冒险";
      default -> type == null ? "" : type;
    };
  }

  /** 变体展示标签；未知变体回落空串，客户端不得自行拼接。 */
  public static String variantLabel(String type, String variant) {
    if (type == null || variant == null || variant.isEmpty()) {
      return "";
    }
    return switch (type) {
      case "GO" -> switch (variant) {
        case "9" -> "9 路 · 快棋";
        case "13" -> "13 路 · 中盘";
        case "19" -> "19 路 · 标准";
        default -> "";
      };
      case "CHECKERS" -> switch (variant) {
        case "CN" -> "中国跳棋 · 六角星盘";
        case "INTL" -> "国际跳棋 · 8×8";
        default -> "";
      };
      case "WEREWOLF" -> switch (variant) {
        case "6" -> "6 人局 · 2 狼人";
        case "8" -> "8 人局 · 3 狼人";
        default -> "";
      };
      default -> "";
    };
  }

  /** 成员在场：只认数据库心跳时间；缺失时间按“未知”处理，界面对 {@code online=null} 按在线展示。 */
  public static boolean present(Member member, LocalDateTime now, int offlineSeconds) {
    return member.lastSeen == null || !member.lastSeen.isBefore(now.minusSeconds(offlineSeconds));
  }

  /** 离线起点毫秒由最后一次心跳推导；Redis 在场缓存不属于大厅侧。 */
  public static Long offlineSince(Member member, LocalDateTime now, int offlineSeconds) {
    return present(member, now, offlineSeconds) || member.lastSeen == null
        ? null : member.lastSeen.toInstant(ZoneOffset.UTC).toEpochMilli();
  }

  public static ObjectNode member(Member member, long hostUserId, long viewerId,
      LocalDateTime now, int offlineSeconds) {
    ObjectNode node = object().put("seat", member.seatNo).put("name", safeName(member.name));
    node.put("avatar", member.avatar);
    node.put("host", member.userId == hostUserId);
    node.put("me", member.userId == viewerId);
    node.put("ready", member.userId == hostUserId || member.ready);
    if (member.lastSeen == null) {
      node.putNull("online");
      node.putNull("offlineSince");
    } else {
      boolean online = present(member, now, offlineSeconds);
      node.put("online", online);
      if (online) {
        node.putNull("offlineSince");
      } else {
        node.put("offlineSince", offlineSince(member, now, offlineSeconds));
      }
    }
    return node;
  }

  public static ObjectNode roomView(Room room, List<Member> members, long viewerId,
      LocalDateTime now, int offlineSeconds) {
    Member me = null;
    int presentCount = 0;
    int included = 0;
    List<String> notReady = new ArrayList<>();
    for (Member member : members) {
      if (member.userId == viewerId) {
        me = member;
      }
      if (present(member, now, offlineSeconds)) {
        presentCount++;
        if (member.userId == room.hostUserId || member.ready) {
          included++;
        } else {
          notReady.add(safeName(member.name));
        }
      }
    }
    MultiplayerGames.GameMeta game = MultiplayerGames.of(room.gameType);
    int required = room.aiFill ? 1 : game.minPlayers();
    boolean startable = included >= required && (included >= 2 || room.aiFill);
    boolean amHost = room.hostUserId == viewerId;
    String blocked = startable ? null
        : presentCount < required ? "NOT_ENOUGH_PLAYERS" : "MEMBER_NOT_READY";

    ObjectNode view = object().put("id", room.id).put("code", room.code)
        .put("gameType", room.gameType).put("gameName", gameName(room.gameType))
        .put("variant", safe(room.variant)).put("variantLabel", variantLabel(room.gameType, room.variant))
        .put("players", room.players).put("visibility", room.visibility)
        .put("status", room.status).put("aiFill", room.aiFill)
        .put("amHost", amHost).put("amMember", me != null)
        .put("mySeat", me == null ? 0 : me.seatNo)
        .put("myReady", me != null && (me.userId == room.hostUserId || me.ready))
        .put("canStart", amHost && !"PLAYING".equals(room.status) && startable);
    if (blocked == null) {
      view.putNull("startBlockedCode");
      view.putArray("startBlockedNames");
    } else {
      view.put("startBlockedCode", blocked);
      ArrayNode names = view.putArray("startBlockedNames");
      for (int index = 0; index < notReady.size() && index < 8; index++) {
        names.add(notReady.get(index));
      }
    }
    if ("COUNTDOWN".equals(room.status) && room.autoStartAt != null) {
      long millis = Duration.between(now, room.autoStartAt).toMillis();
      view.put("autoStartAt", room.autoStartAt.toString());
      view.put("autoStartSeconds", Math.max(0, Math.floorDiv(millis + 999, 1000)));
    } else {
      view.putNull("autoStartAt");
      view.putNull("autoStartSeconds");
    }
    view.put("matchId", room.matchId);
    ArrayNode seatList = view.putArray("members");
    Member[] bySeat = new Member[room.players + 1];
    for (Member member : members) {
      if (member.seatNo >= 1 && member.seatNo <= room.players) {
        bySeat[member.seatNo] = member;
      }
    }
    for (int seat = 1; seat <= room.players; seat++) {
      if (bySeat[seat] == null) {
        seatList.addNull();
      } else {
        seatList.add(member(bySeat[seat], room.hostUserId, viewerId, now, offlineSeconds));
      }
    }
    view.put("seatsFilled", members.size()).put("seatsEmpty", room.players - members.size())
        .put("createdAt", room.createTime.toString()).put("updatedAt", room.updateTime.toString());
    return view;
  }

  public static ObjectNode roomSummary(Room room) {
    String blocked = null;
    if ("PLAYING".equals(room.status)) {
      blocked = "STARTED";
    } else if ("COUNTDOWN".equals(room.status)) {
      blocked = "COUNTDOWN";
    } else if (room.joined >= room.players) {
      blocked = "FULL";
    }
    return object().put("id", room.id).put("code", room.code)
        .put("gameType", room.gameType).put("gameName", gameName(room.gameType))
        .put("variant", safe(room.variant)).put("variantLabel", variantLabel(room.gameType, room.variant))
        .put("players", room.players).put("joined", room.joined).put("status", room.status)
        .put("aiFill", room.aiFill).put("hostName", safeName(room.hostName))
        .put("hostAvatar", room.hostAvatar)
        .put("joinable", "WAITING".equals(room.status) && room.joined < room.players)
        .put("joinBlockedCode", blocked)
        .put("createdAt", room.createTime.toString());
  }

  public static ObjectNode queueView(Queue row, int poolSize, boolean hidden, LocalDateTime now) {
    long waited = Math.max(0, Duration.between(row.enqueuedAt, now).toMillis());
    return object().put("status", "QUEUED").put("gameType", row.gameType)
        .put("gameName", gameName(row.gameType)).put("variant", safe(row.variant))
        .put("variantLabel", variantLabel(row.gameType, row.variant)).put("players", row.players)
        .put("waitedMs", waited).put("poolSize", poolSize).put("hidden", hidden)
        .put("enqueuedAt", row.enqueuedAt.toString());
  }

  /** 统计桶；胜率按 (胜 + 0.5×和) / 场次，零场次为 null。 */
  public static ObjectNode bucket(int played, int wins, int losses, int draws, int unfinished) {
    ObjectNode node = object().put("played", played).put("wins", wins).put("losses", losses)
        .put("draws", draws).put("unfinished", unfinished);
    if (played == 0) {
      node.putNull("winRate");
    } else {
      node.put("winRate", (wins + 0.5 * draws) / played);
    }
    return node;
  }

  public static String safeName(String name) {
    return name == null || name.isBlank() ? "已注销玩家" : name;
  }

  public static String safe(String value) {
    return value == null ? "" : value;
  }
}
