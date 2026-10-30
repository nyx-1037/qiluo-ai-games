package com.qiluo.framework.game;

import static com.qiluo.common.game.GameException.require;

import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelSecurity;
import java.net.InetAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 部署级白名单与 AES-GCM 凭证封装，不支持数据库覆盖出站许可。 */
@Component
public class GameModelSecurity implements ModelSecurity {
  private static final String ENV_NAME = "QILUO_GAME_MODEL_[A-Z0-9_]{1,80}";
  private final Set<String> origins;
  private final Set<String> privateOrigins;
  private final Function<String, String> environment;
  private final SecureRandom random = new SecureRandom();

  @Autowired
  public GameModelSecurity(@Value("${game.ai.allowed-origins:}") String origins,
      @Value("${game.ai.private-origins:}") String privateOrigins) {
    this(origins, privateOrigins, System::getenv);
  }

  public GameModelSecurity(String origins, String privateOrigins,
      Function<String, String> environment) {
    this.origins = split(origins);
    this.privateOrigins = split(privateOrigins);
    this.environment = environment;
  }

  private Set<String> split(String values) {
    return Arrays.stream(values.split(",")).map(String::trim).filter(v -> !v.isEmpty())
        .map(v -> origin(URI.create(v))).collect(Collectors.toUnmodifiableSet());
  }

  private String origin(URI uri) {
    require(uri.getHost() != null && !uri.getHost().contains("%")
        && uri.getUserInfo() == null && uri.getRawQuery() == null
        && uri.getRawFragment() == null, GameException.MODEL, "模型源站格式无效");
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    require(Set.of("https", "http").contains(scheme), GameException.MODEL, "仅支持 HTTP 协议");
    int port = uri.getPort() == -1 ? (scheme.equals("https") ? 443 : 80) : uri.getPort();
    require(port > 0 && port <= 65535, GameException.MODEL, "端口无效");
    return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + ":" + port;
  }

  @Override
  public void validateEndpoint(String endpoint) {
    try {
      URI uri = URI.create(endpoint);
      String origin = origin(uri);
      require(origins.contains(origin), GameException.MODEL, "模型源站未获部署授权");
      require("https".equalsIgnoreCase(uri.getScheme()) || privateOrigins.contains(origin),
          GameException.MODEL, "非 HTTPS 源站需显式部署许可");
      require(!uri.getRawPath().contains("%") && !uri.getPath().contains("..")
          && !uri.getPath().contains("\\"), GameException.MODEL, "模型路径无效");
      resolve(uri.getHost(), privateOrigins.contains(origin));
    } catch (GameException error) {
      throw error;
    } catch (Exception error) {
      throw new GameException(GameException.MODEL, "模型源站校验失败");
    }
  }

  /** 在建立连接时再次执行，返回的地址直接用于连接而不做第二次 DNS 查询。 */
  public InetAddress[] resolve(String host, boolean allowPrivate) throws java.net.UnknownHostException {
    InetAddress[] addresses = InetAddress.getAllByName(host);
    for (InetAddress address : addresses) {
      validateAddress(address, allowPrivate);
    }
    return addresses;
  }

  /** 禁止元数据、组播和地址转换隧道；内网许可也不能覆盖这些硬限制。 */
  void validateAddress(InetAddress address, boolean allowPrivate) {
    byte[] raw = address.getAddress();
    boolean forbidden = address.isAnyLocalAddress() || address.isLinkLocalAddress()
        || address.isMulticastAddress();
    boolean unsafe = address.isLoopbackAddress() || address.isSiteLocalAddress();
    if (raw.length == 4) {
      int a = raw[0] & 0xff;
      int b = raw[1] & 0xff;
      int c = raw[2] & 0xff;
      int d = raw[3] & 0xff;
      forbidden |= a == 0 || a >= 224 || a == 169 && b == 254
          || a == 100 && b == 100 && c == 100 && d == 200;
      unsafe |= a == 100 && (b & 0xc0) == 64 || a == 192 && b == 0
          || a == 198 && (b == 18 || b == 19 || b == 51 && c == 100)
          || a == 203 && b == 0 && c == 113;
    } else if (raw.length == 16) {
      // AWS IPv6 元数据、NAT64、6to4、Teredo 和 IPv4 兼容表示一律拒绝。
      forbidden |= Arrays.equals(raw, new byte[] {(byte) 0xfd, 0, 0x0e, (byte) 0xc2,
          0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0x54});
      forbidden |= raw[0] == 0 && raw[1] == 0x64 && raw[2] == (byte) 0xff
          && raw[3] == (byte) 0x9b;
      forbidden |= raw[0] == 0x20 && (raw[1] == 2 || raw[1] == 1 && raw[2] == 0 && raw[3] == 0);
      boolean compatible = true;
      for (int i = 0; i < 12; i++) {
        compatible &= raw[i] == 0;
      }
      forbidden |= compatible && !address.isLoopbackAddress();
      unsafe |= (raw[0] & 0xfe) == 0xfc;
    }
    require(!forbidden && (!unsafe || allowPrivate), GameException.MODEL,
        "禁止访问私网、特殊用途或元数据地址");
  }

  public boolean privateAllowed(String endpoint) {
    return privateOrigins.contains(origin(URI.create(endpoint)));
  }

  @Override
  public String storeCredential(String type, String input) {
    require(input != null && !input.isBlank() && input.length() <= 4096
        && !input.contains("\r") && !input.contains("\n"), 400, "凭证输入无效");
    if ("ENV".equals(type)) {
      require(input.matches(ENV_NAME), 400, "凭证环境变量必须使用 QILUO_GAME_MODEL_ 专用前缀");
      return "env:" + input;
    }
    require("ENCRYPTED".equals(type), 400, "凭证类型无效");
    try {
      byte[] nonce = new byte[12];
      random.nextBytes(nonce);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, nonce));
      cipher.updateAAD("qiluo-game-v1".getBytes(StandardCharsets.UTF_8));
      byte[] encrypted = cipher.doFinal(input.getBytes(StandardCharsets.UTF_8));
      return "gcm:v1:" + Base64.getEncoder().encodeToString(
          ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array());
    } catch (Exception error) {
      throw new GameException(GameException.MODEL, "主密钥未配置或加密失败，禁止明文保存");
    }
  }

  private SecretKeySpec key() {
    String value = environment.apply("QILUO_GAME_MASTER_KEY");
    require(value != null && !value.isBlank(), GameException.MODEL, "缺少游戏主密钥");
    byte[] bytes = Base64.getDecoder().decode(value);
    require(bytes.length == 32, GameException.MODEL, "游戏主密钥必须为 256 位");
    return new SecretKeySpec(bytes, "AES");
  }

  public String resolveCredential(String reference) {
    try {
      require(reference != null, GameException.MODEL, "凭证不可用");
      String result;
      if (reference.startsWith("env:")) {
        String name = reference.substring(4);
        require(name.matches(ENV_NAME), GameException.MODEL, "凭证环境变量无效");
        result = environment.apply(name);
      } else {
        require(reference.startsWith("gcm:v1:"), GameException.MODEL, "凭证格式无效");
        byte[] bytes = Base64.getDecoder().decode(reference.substring(7));
        require(bytes.length >= 29, GameException.MODEL, "凭证密文无效");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Arrays.copyOf(bytes, 12)));
        cipher.updateAAD("qiluo-game-v1".getBytes(StandardCharsets.UTF_8));
        result = new String(cipher.doFinal(Arrays.copyOfRange(bytes, 12, bytes.length)),
            StandardCharsets.UTF_8);
      }
      require(result != null && !result.isBlank() && result.length() <= 4096
          && !result.contains("\r") && !result.contains("\n"), GameException.MODEL, "凭证不可用");
      return result;
    } catch (Exception error) {
      throw new GameException(GameException.MODEL, "凭证不可用");
    }
  }

  @Override
  public boolean configured(String reference) {
    try {
      resolveCredential(reference);
      return true;
    } catch (GameException unavailable) {
      return false;
    }
  }
}
