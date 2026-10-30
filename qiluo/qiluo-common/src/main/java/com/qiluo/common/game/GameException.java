package com.qiluo.common.game;

/** 游戏错误只允许本地固定文案。 */
public class GameException extends RuntimeException {
  public static final int CONFLICT = 409;
  public static final int QUOTA = 4601;
  public static final int MODEL = 4602;
  public static final int QUEUED = 4603;
  private final int code;

  public GameException(int code, String message) {
    super(message);
    this.code = code;
  }

  public int getCode() {
    return code;
  }

  public static void require(boolean condition, int code, String message) {
    if (!condition) {
      throw new GameException(code, message);
    }
  }
}
