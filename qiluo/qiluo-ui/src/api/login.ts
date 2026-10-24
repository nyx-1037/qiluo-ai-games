// 认证 / 菜单相关接口
// 契约：POST /login、POST /logout、GET /getInfo、GET /getRouters
//       GET /captcha/generate、POST /captcha/check（滑块验证码，批次 8 前端组件接入）
import request from '@/utils/request'
import type {
  ApiResponse,
  CaptchaCheckResult,
  CaptchaGenerateResult,
  InfoResult,
  LoginFormData,
  LoginResult,
  MenuItem,
  SiteConfigResult,
} from '@/types/api'

// 登录（返回 { code, msg, token }，token 平铺顶层）
export function login(data: LoginFormData) {
  return request.post<LoginResult>('/login', data)
}

// 退出登录
export function logout() {
  return request.post<ApiResponse<null>>('/logout')
}

// 获取当前用户信息（user/roles/permissions 平铺顶层）
export function getInfo() {
  return request.get<InfoResult>('/getInfo')
}

// 获取动态路由菜单树（data 包裹 RouterVo 数组）
export function getRouters() {
  return request.get<ApiResponse<MenuItem[]>>('/getRouters')
}

// 生成滑块验证码：{ captcha: tianai ImageCaptchaVO（背景/滑块图）, secretKey }
export function captchaGenerate() {
  return request.get<CaptchaGenerateResult>('/captcha/generate')
}

// 校验滑块验证码：{ secretKey, pointJSON } → { ticket, uuid }（登录时 code=ticket、uuid 透传）
export function captchaCheck(data: { secretKey: string; pointJSON: string }) {
  return request.post<CaptchaCheckResult>('/captcha/check', data)
}

// 限流验证码校验（匿名可调）：消费一次性 ticket，对当前 IP/用户授予限流信任期（429 守卫自动调用）
export function captchaVerify(data: { code: string; uuid: string }) {
  return request.post<ApiResponse<null>>('/captcha/verify', data)
}

// 站点公开配置（匿名可读）：siteName/siteTitle 平铺顶层；registerEnabled/captchaEnabled 为布尔
export function getSiteConfig() {
  return request.get<SiteConfigResult>('/site/config')
}

// 自助注册（是否开放由后端 sys.account.registerEnabled 控制；code=ticket、uuid 来自滑块验证码）
export function register(data: LoginFormData) {
  return request.post<ApiResponse<null>>('/register', data)
}

// 统一导出类型别名，避免业务侧直接依赖 types 路径
export type {
  ApiResponse,
  CaptchaCheckResult,
  CaptchaGenerateResult,
  InfoResult,
  LoginFormData,
  LoginResult,
  MenuItem,
  SiteConfigResult,
}
