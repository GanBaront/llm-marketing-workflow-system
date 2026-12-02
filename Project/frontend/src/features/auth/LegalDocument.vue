<script setup lang="ts">
// 组件职责：法律文档页，根据路由路径（/legal/privacy 或 /legal/terms）展示隐私政策或用户协议的说明文本。
import { useRoute } from 'vue-router'
const route=useRoute()
const privacy=route.path.endsWith('privacy')
</script>
<template><main class="legal"><RouterLink to="/login">← 返回登录</RouterLink><h1>{{privacy?'隐私政策':'用户协议'}}</h1><p class="notice">当前为开发阶段说明文本，上线前请由项目方审定并替换为正式法律文本。</p><template v-if="privacy"><h2>信息使用</h2><p>新账号使用用户自定义账号作为登录标识。平台保存账号、密码哈希、协议同意时间、图形验证码和登录会话等保障账户安全所需信息。既有邮箱或手机号账号仍可能用于密码重置。</p><h2>安全与保存</h2><p>密码不以明文保存；会话令牌以哈希形式存储。验证码具有有效期和尝试次数限制。账号资料仅用于提供平台功能及保障账户安全。</p><h2>用户权利</h2><p>如需查询、更正或删除账户信息，请联系平台管理方。</p></template><template v-else><h2>账户责任</h2><p>用户应设置并妥善保管自定义账号和密码，对账户中的操作负责。自定义账号暂不支持通过邮箱或手机号自助找回密码；已有邮箱或手机号账号可使用对应联系方式申请重置。</p><h2>合理使用</h2><p>不得利用平台实施违法行为、攻击服务或滥用验证码、生成与审核功能。</p><h2>内容责任</h2><p>AI 生成内容仅供辅助参考，发布前应核实商品事实、版权及适用法规。</p></template></main></template>
<style scoped>.legal{max-width:760px;margin:7vh auto;padding:36px;background:#fff;border:1px solid #e8eaf0;border-radius:10px;color:#303548;line-height:1.8}.legal a{color:#6558f5;cursor:pointer}.legal h1{margin-top:28px}.legal h2{margin-top:24px;font-size:17px}.notice{padding:12px;background:#fff7e8;color:#8a6420;border-radius:6px}</style>
