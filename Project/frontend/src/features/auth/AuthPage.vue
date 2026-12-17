<script setup lang="ts">
import AuthCanvas from './AuthCanvas.vue'
import CredentialInput from './CredentialInput.vue'
import { passwordHint, strongPassword, usernameHint, validContact, validPassword, validUsername } from './credentials'
// 组件职责：认证页面，按路由模式提供登录、注册（可由环境变量关闭）和忘记密码三种表单，左侧为品牌宣传区。
// 主要交互：表单校验（账号格式/密码强度/图形验证码）、发送邮箱或短信验证码（60 秒倒计时）、提交后跳转登录或工作台。
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute,useRouter } from 'vue-router'
import axios from 'axios'
import { http } from '../../shared/api/http'
import { ElMessage } from 'element-plus'
import { Eye, EyeClosed } from 'lucide-vue-next'
const route = useRoute()
const router = useRouter()
const mode = ref(String(route.meta.authMode || 'login'))
const registrationEnabled = import.meta.env.VITE_AUTH_REGISTRATION_ENABLED !== 'false'
const account = ref('')
const password = ref('')
const confirm = ref('')
const code = ref('')
const captchaId = ref('')
const captcha = ref('')
const image = ref('')
const remember = ref(false)
const terms = ref(false)
const busy = ref(false)
const sendingCode = ref(false)
const secondsUntilResend = ref(0)
const showPassword = ref(false)
const showConfirm = ref(false)
const accountTouched = ref(false)
const passwordTouched = ref(false)
const loginError = ref('')
let countdownTimer: ReturnType<typeof setInterval> | undefined

watch(() => route.meta.authMode, (value) => {
  mode.value = String(value || 'login')
  if (mode.value === 'register' && !validUsername(account.value)) account.value = ''
  if (mode.value === 'forgot' && !validContact(account.value)) account.value = ''
  secondsUntilResend.value = 0
  code.value = ''
  password.value = ''
  confirm.value = ''
  captcha.value = ''
  showPassword.value = false
  showConfirm.value = false
  accountTouched.value = false
  passwordTouched.value = false
  loginError.value = ''
  if (countdownTimer) clearInterval(countdownTimer)
  if (mode.value !== 'register' || registrationEnabled) void refreshCaptcha()
})
onBeforeUnmount(() => { if (countdownTimer) clearInterval(countdownTimer) })

const validAccount = computed(() => mode.value === 'register'
  ? validUsername(account.value)
  : validContact(account.value) || (mode.value === 'login' && validUsername(account.value)))
const accountError = computed(() => {
  const hint = mode.value === 'register' ? usernameHint
    : mode.value === 'forgot' ? '请输入注册时使用的邮箱或手机号' : '请输入有效账号'
  return !account.value && accountTouched.value
    ? mode.value === 'register' ? '请输入自定义账号' : '请输入账号'
    : account.value && !validAccount.value ? hint : ''
})
const passwordError = computed(() => mode.value === 'login' && passwordTouched.value && !password.value
  ? '请输入密码' : '')

async function refreshCaptcha() {
  captcha.value = ''
  captchaId.value = ''
  image.value = ''
  try {
    const response = await http.get('/v1/auth/captcha')
    captchaId.value = response.data.captchaId
    image.value = response.data.imageData
  } catch {
    ElMessage.error('验证码加载失败')
  }
}

async function sendCode(event: MouseEvent) {
  if (sendingCode.value || secondsUntilResend.value > 0) return
  if (!(event.currentTarget as HTMLButtonElement).form?.reportValidity()) return
  if (!validContact(account.value)) return ElMessage.warning('请输入有效邮箱或手机号')
  if (!captchaId.value || !captcha.value) return ElMessage.warning('请填写图形验证码')
  sendingCode.value = true
  try {
    await http.post('/v1/auth/code', {
      account: account.value,
      captchaId: captchaId.value,
      captchaAnswer: captcha.value,
      purpose: 'RESET',
    })
    secondsUntilResend.value = 60
    if (countdownTimer) clearInterval(countdownTimer)
    countdownTimer = setInterval(() => {
      secondsUntilResend.value -= 1
      if (secondsUntilResend.value <= 0 && countdownTimer) clearInterval(countdownTimer)
    }, 1000)
    ElMessage.success('如账号可用，请查看邮箱或短信中的验证码')
  } catch {
    ElMessage.error('发送失败，请检查验证码或邮件服务配置')
  } finally {
    captcha.value = ''
    await refreshCaptcha()
    sendingCode.value = false
  }
}

async function submit() {
  if (busy.value) return
  if (!validAccount.value) {
    accountTouched.value = true
    return ElMessage.warning(accountError.value || '请输入账号')
  }
  if (mode.value === 'login' && !validPassword(password.value)) {
    passwordTouched.value = true
    return ElMessage.warning('请输入密码')
  }
  if (mode.value !== 'login' && (!strongPassword(password.value) || password.value !== confirm.value)) {
    return ElMessage.warning('请检查密码强度及确认密码')
  }
  if (mode.value === 'register' && !terms.value) return ElMessage.warning('请先同意用户协议和隐私政策')
  if ((mode.value === 'login' || mode.value === 'register') && (!captchaId.value || !captcha.value)) {
    return ElMessage.warning('请填写图形验证码')
  }

  busy.value = true
  try {
    if (mode.value === 'login') {
      await http.post('/v1/auth/login', {
        account: account.value,
        password: password.value,
        captchaId: captchaId.value,
        captchaAnswer: captcha.value,
        rememberMe: remember.value,
      })
      const requested = typeof route.query.redirect === 'string' ? route.query.redirect : ''
      const destination = requested.startsWith('/') && !requested.startsWith('//') ? requested : '/workspace'
      await router.replace(destination)
    } else if (mode.value === 'register') {
      await http.post('/v1/auth/register', {
        account: account.value,
        password: password.value,
        captchaId: captchaId.value,
        captchaAnswer: captcha.value,
        acceptedTerms: terms.value,
      })
      ElMessage.success('注册成功，请登录')
      await router.push('/login')
    } else {
      await http.post('/v1/auth/recover', {
        account: account.value,
        code: code.value,
        newPassword: password.value,
      })
      ElMessage.success('密码已重置，请登录')
      await router.push('/login')
    }
  } catch (error) {
    loginError.value = mode.value === 'login' ? '账号或密码错误，或验证码无效' : ''
    const responseMessage = axios.isAxiosError(error) && typeof error.response?.data?.message === 'string'
      ? error.response.data.message : ''
    ElMessage.error(mode.value === 'login' ? '账号或密码错误，或验证码无效'
      : responseMessage || '操作失败，请检查验证码及输入内容')
    if (mode.value === 'login' || mode.value === 'register') {
      captcha.value = ''
      await refreshCaptcha()
    }
  } finally {
    busy.value = false
  }
}
if (mode.value !== 'register' || registrationEnabled) void refreshCaptcha()
function shiftArtwork(event: PointerEvent) {
  if (event.pointerType === 'touch' || (event.target instanceof Element && event.target.closest('.auth-panel'))) return
  const shell = event.currentTarget as HTMLElement
  const rect = shell.getBoundingClientRect()
  const x = (event.clientX - rect.left) / rect.width
  const y = (event.clientY - rect.top) / rect.height
  shell.style.setProperty('--light-x', x * 100 + '%')
  shell.style.setProperty('--light-y', y * 100 + '%')
  shell.style.setProperty('--shift-x', (x * 2 - 1) * Math.min(108, rect.width * 0.075) + 'px')
  shell.style.setProperty('--shift-y', (y * 2 - 1) * Math.min(78, rect.height * 0.1) + 'px')
}
function resetArtwork(event: PointerEvent) {
  const panel = event.currentTarget as HTMLElement
  panel.style.removeProperty('--light-x')
  panel.style.removeProperty('--light-y')
  panel.style.removeProperty('--shift-x')
  panel.style.removeProperty('--shift-y')
}
</script>
<template>
  <main class="auth-shell" @pointermove="shiftArtwork" @pointerleave="resetArtwork" @pointercancel="resetArtwork">
    <section class="auth-brand">
      <AuthCanvas />
      <div class="brand-content">
        <header class="brand-heading">
          <div class="mark" aria-hidden="true">✦</div>
          <div><h1>灵感设计室</h1><p>AI 营销工作台</p></div>
        </header>
        <p class="brand-note">让每一次创作，都更有依据。</p>
      </div>
    </section>
    <section class="auth-panel">
      <div class="form-head">
        <span>欢迎使用</span>
        <h2>{{ mode === 'login' ? '登录账号' : mode === 'register' ? (registrationEnabled ? '创建账号' : '自助注册暂未开放') : '重置密码' }}</h2>
        <p>{{ mode === 'register' ? '设置自定义账号和密码即可加入工作空间' : mode === 'forgot' ? '使用注册时绑定的邮箱或手机号重置密码；纯自定义账号请联系管理员' : '使用账号和密码安全访问工作空间' }}</p>
      </div>
      <div v-if="mode === 'register' && !registrationEnabled" class="registration-closed">
        当前暂停自助注册。如需开通账号，请联系管理员。
      </div>
      <form v-else :key="mode" @submit.prevent="submit">
        <label>{{ mode === 'register' ? '自定义账号' : mode === 'forgot' ? '注册邮箱 / 手机号' : '账号' }}
          <CredentialInput v-model="account" :kind="mode === 'register' ? 'username' : 'account'" autocomplete="username"
            :placeholder="mode === 'register' ? '3–32 位英文字母、数字、下划线或连字符' : mode === 'forgot' ? '请输入注册时使用的邮箱或手机号' : '请输入账号'"
            @blur="accountTouched = true" @update:model-value="accountTouched = true; loginError = ''"/>
          <small v-if="accountError">{{ accountError }}</small>
        </label>
        <label v-if="mode === 'forgot'">验证码
          <div class="code-row">
            <input v-model="code" inputmode="numeric" maxlength="6" autocomplete="one-time-code" placeholder="请输入验证码">
            <button type="button" :disabled="sendingCode || secondsUntilResend > 0" @click="sendCode">
              {{ sendingCode ? '发送中…' : secondsUntilResend > 0 ? `重新获取（${secondsUntilResend}s）` : '获取验证码' }}
            </button>
          </div>
        </label>
        <div class="password-field">
          <label for="auth-password">密码</label>
          <div class="password-row">
            <CredentialInput id="auth-password" v-model="password" :type="showPassword ? 'text' : 'password'"
              :autocomplete="mode === 'login' ? 'current-password' : 'new-password'" placeholder="请输入密码"
              @update:model-value="passwordTouched = true; loginError = ''"/>
            <button type="button" class="toggle-password" :aria-label="showPassword ? '隐藏密码' : '显示密码'"
              @mousedown.prevent @click="showPassword = !showPassword">
              <component :is="showPassword ? Eye : EyeClosed" :size="19" aria-hidden="true" />
            </button>
          </div>
          <small v-if="passwordError">{{ passwordError }}</small>
          <small v-if="loginError">{{ loginError }}</small>
          <small v-if="mode !== 'login' && password && !strongPassword(password)">{{ passwordHint }}</small>
        </div>
        <div v-if="mode !== 'login'" class="password-field">
          <label for="auth-confirm">确认密码</label>
          <div class="password-row">
            <CredentialInput id="auth-confirm" v-model="confirm" :type="showConfirm ? 'text' : 'password'" autocomplete="new-password" placeholder="再次输入密码"/>
            <button type="button" class="toggle-password" :aria-label="showConfirm ? '隐藏确认密码' : '显示确认密码'"
              @mousedown.prevent @click="showConfirm = !showConfirm">
              <component :is="showConfirm ? Eye : EyeClosed" :size="19" aria-hidden="true" />
            </button>
          </div>
          <small v-if="confirm && confirm !== password">两次密码不一致</small>
        </div>
        <div class="captcha-row">
          <input v-model="captcha" inputmode="numeric" maxlength="4" aria-label="图形验证码" placeholder="图形验证码" @input="loginError = ''">
          <img v-if="image" :src="image" alt="图形验证码，点击刷新" title="点击刷新验证码" @click="refreshCaptcha">
          <button type="button" @click="refreshCaptcha">换一张</button>
        </div>
        <label v-if="mode === 'register'" class="terms">
          <input v-model="terms" type="checkbox">我已阅读并同意
          <RouterLink to="/legal/terms">用户协议</RouterLink> 和
          <RouterLink to="/legal/privacy">隐私政策</RouterLink>
        </label>
        <label v-if="mode === 'login'" class="remember">
          <input v-model="remember" type="checkbox">记住我
          <RouterLink to="/forgot-password">忘记密码？</RouterLink>
        </label>
        <button class="submit" type="submit" :disabled="busy">
          {{ busy ? '请稍候…' : mode === 'login' ? '登录' : mode === 'register' ? '注册' : '重置密码' }}
        </button>
      </form>
      <div v-if="mode === 'login'" class="switch">
        <template v-if="registrationEnabled">还没有账号？ <RouterLink to="/register">立即注册</RouterLink></template>
        <span v-else>自助注册暂未开放</span>
      </div>
      <div v-else-if="mode === 'register'" class="switch">
        已有账号？ <RouterLink to="/login">返回登录</RouterLink>
      </div>
      <div v-else class="switch">
        <RouterLink to="/login">返回登录</RouterLink>
      </div>
    </section>
  </main>
</template>
<style scoped>
.auth-shell{min-height:100vh;display:grid;grid-template-columns:1fr 1fr;color:#202338;
  background:
    radial-gradient(ellipse at 33% 29%, #d4cff4ad, transparent 55%),
    radial-gradient(ellipse at 5% 95%, #c6d7f3bf, transparent 52%),
    linear-gradient(112deg, #f1edfa 8%, #eae8f8 45%, #edf0fa 76%, #f5f2fa);
}
.auth-brand{position:relative;overflow:hidden;isolation:isolate;display:grid;place-items:center;padding:40px clamp(18px,3vw,56px);min-width:0}
.brand-content{position:relative;width:fit-content;z-index:1}
.brand-heading{display:flex;align-items:center;gap:14px}
.mark{width:48px;height:48px;display:grid;place-items:center;border-radius:13px;background:#6558f5;color:white;font-size:26px}
.brand-heading h1{font-size:clamp(32px,3.5vw,60px);margin:0;letter-spacing:.02em}
.brand-heading p,.brand-note{color:#666280}.brand-heading p{margin:3px 0 0;font-size:13px}
.brand-note{margin:20px 0 0 62px;font-size:13px}
.auth-panel{box-sizing:border-box;width:min(460px,calc(100% - 48px));margin:auto;padding:36px;background:#fff;border:1px solid #E8EAF0;border-radius:10px;box-shadow:0 2px 12px rgba(30,40,80,.04)}
.form-head span{color:#6558F5;font-size:13px}.form-head h2{font-size:22px;font-weight:600;margin:10px 0}.form-head p{color:#697386;font-size:14px;line-height:1.6;margin:0 0 24px}
form > label,.password-field{display:block;font-size:14px;font-weight:500;margin:16px 0}
input:not([type=checkbox]){box-sizing:border-box;width:100%;border:1px solid #E8EAF0;border-radius:6px;padding:11px 12px;margin-top:8px;font:inherit;color:#202338;background:#fff;transition:border-color .15s,box-shadow .15s}
input:not([type=checkbox]):focus{outline:none;border-color:#6558F5;box-shadow:0 0 0 3px rgba(101,88,245,.12)}
small{display:block;color:#E05252;font-size:13px;line-height:1.5;margin-top:5px}
.code-row,.captcha-row{display:flex;align-items:center;gap:8px}.code-row input,.captcha-row input{flex:1;min-width:0}
.password-row{position:relative;margin-top:8px}
.password-row input:not([type=checkbox]){display:block;margin-top:0;padding-right:46px}
.password-row input::-ms-reveal{display:none}
.toggle-password{position:absolute;inset:0 0 0 auto;width:44px;display:grid;place-items:center;padding:0;border:0;border-radius:6px;background:transparent;color:#697386;cursor:pointer}
.toggle-password:hover,.toggle-password:focus-visible{color:#6558F5}
.toggle-password:focus-visible{outline:2px solid currentColor;outline-offset:-4px}
.code-row button,.captcha-row button{border:0;background:none;color:#6558F5;cursor:pointer;white-space:nowrap}.code-row button:disabled{color:#9AA2B1;cursor:default}
.captcha-row{margin-top:16px}.captcha-row img{width:120px;height:42px;object-fit:cover;border-radius:6px;border:1px solid #E8EAF0;cursor:pointer}
.remember,.terms{display:flex!important;align-items:center;gap:8px;font-weight:400!important;flex-wrap:wrap}.remember a{margin-left:auto}
.terms input,.remember input{accent-color:#6558F5}.submit{width:100%;padding:12px;background:#6558F5;color:#fff;border:0;border-radius:6px;font-size:15px;font-weight:600;cursor:pointer;transition:background .15s,box-shadow .15s}.submit:hover{background:#5145D9;box-shadow:0 3px 10px rgba(81,69,217,.18)}.submit:disabled{opacity:.6;cursor:wait}
.switch{text-align:center;margin-top:20px;color:#697386;font-size:14px}.registration-closed{padding:16px;border:1px solid #E8EAF0;border-radius:8px;background:#F5F6FA;color:#697386;font-size:14px;line-height:1.7}
a{color:#6558F5;cursor:pointer;text-decoration:none}a:hover{text-decoration:underline}
@media(max-width:700px){.auth-shell{grid-template-columns:1fr}.auth-brand{display:none}.auth-panel{width:calc(100% - 32px);margin:24px auto;padding:24px}}
</style>
