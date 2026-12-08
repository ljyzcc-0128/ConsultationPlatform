import { useEffect, useRef, useState } from 'react';
import { Form, message, type FormInstance } from 'antd';
import { useNavigate, useLocation } from 'react-router-dom';
import { isAxiosError } from 'axios';
import { useAuth } from '../../auth/AuthContext';
import { useTheme } from '../../theme/ThemeProvider';

/**
 * IAM 授权配置动态获取：运行时请求后端 GET /api/auth/sso/config
 * （返回 authorizeUrl / clientId / enabled，随后端 yml 或环境变量切换，
 * 换环境无需重建前端）。后端不可达时降级用构建期变量
 * VITE_IAM_AUTHORIZE_URL / VITE_IAM_CLIENT_ID；代码中不写死任何环境地址。
 */

/**
 * 登录页
 *
 * 两种登录方式：
 * - 本地模式（LOCAL 认证）：用户名 + 密码登录，密码由管理员在用户管理中设置。
 * - IAM（晶彩）账号登录：整页跳转 JIP 网关 IAM4_OAuth_getCode 授权端点，
 *   在晶彩账号密码认证页完成登录后，IAM 302 回 /api/auth/sso/callback 携带 code，
 *   复用单点登录主流程换 token 并签发 JWT（/sso/landing 落地）。
 *
 * 工业风双主题（暖白亮色 / 深绿暗色）由全局 theme.css 控制。
 */
type LoginForm = { username: string; password: string };

function FieldError({
  name,
  form,
}: {
  name: 'username' | 'password';
  form: FormInstance<LoginForm>;
}) {
  return (
    <Form.Item<LoginForm> noStyle shouldUpdate>
      {() => {
        const err = form.getFieldError(name)[0];
        return err ? (
          <div
            style={{
              color: '#e05252',
              fontSize: 11.5,
              marginTop: 6,
              position: 'relative',
              zIndex: 2,
            }}
            role="alert"
          >
            {err}
          </div>
        ) : null;
      }}
    </Form.Item>
  );
}

export function LoginPage() {
  const { login, loading } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const { theme, toggleTheme } = useTheme();
  const [submitting, setSubmitting] = useState(false);
  const [redirecting, setRedirecting] = useState(false);
  const [form] = Form.useForm<LoginForm>();

  const onFinish = async (values: LoginForm) => {
    setSubmitting(true);
    try {
      await login(values.username.trim(), 'LOCAL', values.password);
      // 登录成功默认进分析中心首页；受保护路由拦截时回跳原页
      const from = (location.state as { from?: string } | null)?.from ?? '/analysis';
      navigate(from, { replace: true });
    } catch (e) {
      // 401=认证失败（用户名/密码错误或未设置密码）；其余按通用错误提示
      message.error(
        isAxiosError(e) && e.response?.status === 401
          ? '登录失败：用户名或密码错误'
          : '登录失败，请稍后重试',
      );
    } finally {
      setSubmitting(false);
    }
  };

  /* IAM 登录入口：整页跳转 IAM 授权端点（getCode）。回调地址（redirect_uri）
   * 优先取后端 /api/auth/sso/config 下发的 callbackUrl —— 该值与 IAM 回调白名单
   * 登记地址严格一致，避免按当前访问域名/IP 拼接导致 403「回调地址不在白名单内」；
   * 后端未下发时回退按当前站点 origin 拼接。授权地址/租户 ID 同样运行时读取，
   * 后端不可达时降级构建期 VITE_IAM_* 变量；均不可用则提示配置缺失。
   * target 为登录后要落地的站内路径（受保护路由拦截时的 from），拼进回调 query，
   * 由后端回调透传到落地页 /sso/landing?target=，实现"免登直达"。
   * silent=true 用于深链自动触发：IAM 未启用/配置缺失时静默返回，保留本地登录表单。 */
  const startIamLogin = async (target?: string, silent = false) => {
    setRedirecting(true);
    // 回退回调地址（后端未下发 callbackUrl 时）：按当前站点 origin 自动拼接
    const originCallback = `${window.location.origin}/api/auth/sso/callback`;
    // 目标深链统一追加为 query 参数（兼容 callbackUrl 已带 / 不带 query 的情况）
    const withTarget = (full: string) =>
      target ? `${full}${full.includes('?') ? '&' : '?'}target=${encodeURIComponent(target)}` : full;
    const buildRedirect = (authorizeUrl: string, clientId: string, callback: string) =>
      `${authorizeUrl}?client_id=${encodeURIComponent(clientId)}` +
      `&response_type=code&redirect_uri=${encodeURIComponent(callback)}`;
    try {
      const res = await fetch('/api/auth/sso/config');
      if (res.ok) {
        const raw = (await res.json()) as {
          data?: { enabled?: string; authorizeUrl?: string; clientId?: string; callbackUrl?: string };
          enabled?: string;
          authorizeUrl?: string;
          clientId?: string;
          callbackUrl?: string;
        };
        // 后端统一包装 {code, message, data}；兼容未包装旧格式
        const cfg = raw.data ?? raw;
        if (cfg.enabled === 'false') {
          if (!silent) message.warning('IAM 登录未启用（后端 sso.enabled=false）');
          setRedirecting(false);
          return;
        }
        if (cfg.authorizeUrl && cfg.clientId) {
          window.location.href = buildRedirect(
            cfg.authorizeUrl,
            cfg.clientId,
            withTarget(cfg.callbackUrl || originCallback),
          );
          return;
        }
      }
    } catch {
      /* 后端不可达，降级构建期变量 */
    }
    const authorizeUrl = import.meta.env.VITE_IAM_AUTHORIZE_URL as string | undefined;
    const clientId = import.meta.env.VITE_IAM_CLIENT_ID as string | undefined;
    if (authorizeUrl && clientId) {
      window.location.href = buildRedirect(authorizeUrl, clientId, withTarget(originCallback));
      return;
    }
    if (!silent) {
      message.error('IAM 登录配置缺失：后端 /api/auth/sso/config 不可达，且未配置 VITE_IAM_* 变量');
    }
    setRedirecting(false);
  };

  const fromTarget = (location.state as { from?: string } | null)?.from;

  /* 免登直达：卡片等深链被受保护路由拦截时会带 location.state.from，
   * 此时自动发起 IAM 静默授权（晶彩容器内免登），不再先展示登录页。仅自动触发一次。 */
  const autoStarted = useRef(false);
  useEffect(() => {
    if (fromTarget && !autoStarted.current) {
      autoStarted.current = true;
      void startIamLogin(fromTarget, true);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div className="login-page">
      {/* 主题切换 */}
      <button
        className="theme-switch"
        type="button"
        onClick={toggleTheme}
        aria-label="切换主题"
      >
        切换：{theme === 'cool' ? '亮色版' : '暗色版'}
      </button>

      {/* 登录卡片 */}
      <div className="card">
        <Form<LoginForm>
          form={form}
          onFinish={onFinish}
          initialValues={{ username: 'admin' }}
          layout="vertical"
        >
          <div className="brand">
            <img className="brand-logo" src="/brand-lockup.png" alt="储能智讯 ESS DYNAMIS" />
            <div className="subtitle">From Potential to Possibility</div>
          </div>

          <div className="field">
            <label htmlFor="login-username">
              <span className="req">*</span>用户名
            </label>
            <div className="input-wrap">
              <Form.Item<LoginForm>
                name="username"
                rules={[{ required: true, message: '请输入用户名' }]}
                noStyle
              >
                <input
                  id="login-username"
                  className="login-input"
                  type="text"
                  placeholder="请输入用户名"
                  autoComplete="username"
                />
              </Form.Item>
            </div>
            <FieldError name="username" form={form} />
          </div>

          <div className="field">
            <label htmlFor="login-password">
              <span className="req">*</span>密码
            </label>
            <div className="input-wrap">
              <Form.Item<LoginForm>
                name="password"
                rules={[{ required: true, message: '请输入密码' }]}
                noStyle
              >
                <input
                  id="login-password"
                  className="login-input"
                  type="password"
                  placeholder="请输入密码"
                  autoComplete="current-password"
                />
              </Form.Item>
            </div>
            <FieldError name="password" form={form} />
          </div>

          <button
            className="btn-login"
            type="submit"
            disabled={submitting || loading}
          >
            登 录
          </button>

          <div className="footnote">
            企业用户（晶彩账号） ·{' '}
            <button
              type="button"
              className="footnote-link"
              onClick={() => startIamLogin(fromTarget)}
              disabled={redirecting}
            >
              {redirecting ? '跳转中…' : 'IAM 账号登录'}
            </button>
          </div>
        </Form>
      </div>
    </div>
  );
}
