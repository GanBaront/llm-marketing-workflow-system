const phone = /^\+?[1-9]\d{7,14}$/
export const usernameHint = '账号为 3–32 位，以英文字母或数字开头，可含下划线和连字符，不能使用手机号或邮箱'
export const passwordHint = '密码为 10–72 位，需包含大小写英文字母、数字和半角符号'

export function validUsername(value: string) {
  return /^[A-Za-z0-9][A-Za-z0-9_-]{2,31}$/.test(value) && !phone.test(value)
}

export function validContact(value: string) {
  return value.length <= 254 && /^[\x21-\x7e]+$/.test(value)
    && (phone.test(value) || /^[^@]+@[^@]+\.[^@]+$/.test(value))
}

export function validPassword(value: string) {
  return /^[\x20-\x7e]{1,72}$/.test(value) && value.trim().length > 0
}

export function strongPassword(value: string) {
  return validPassword(value) && value.length >= 10 && /[a-z]/.test(value)
    && /[A-Z]/.test(value) && /[0-9]/.test(value) && /[^A-Za-z0-9 ]/.test(value)
}
