<script setup lang="ts">
import { ref } from "vue";
import { api } from "../core/api";
import { passwordIssue } from "../core/display";
const email = ref(""),
  code = ref(""),
  next = ref(""),
  busy = ref(false),
  info = ref("");
async function submit(reset: boolean) {
  if (busy.value) return;
  if (!email.value.includes("@")) {
    info.value = "请填写已验证的邮箱。";
    return;
  }
  if (reset && (!code.value || passwordIssue(next.value))) {
    info.value = "请填写邮件中的凭据和符合要求的新密码。";
    return;
  }
  busy.value = true;
  try {
    const ok = await api<boolean>(
      reset ? "/api/recovery/reset" : "/api/recovery/request",
      "POST",
      reset
        ? { email: email.value, code: code.value, next: next.value }
        : { email: email.value },
    );
    info.value = reset
      ? ok
        ? "密码已重置，所有设备需要重新登录。"
        : "凭据无效或已过期。"
      : "如果邮箱已验证，请在十分钟内查看邮件。每分钟最多发送一次。";
  } catch {
    info.value = "找回服务未启用或暂不可用，请稍后再试。";
  } finally {
    busy.value = false;
    code.value = "";
    next.value = "";
  }
}
</script>
<template>
  <el-card style="max-width: 520px; margin: auto"
    ><h1>找回密码</h1>
    <p>仅限已验证邮箱。演示环境的邮件仅投递到本机隔离收件箱。</p>
    <el-form label-position="top" @submit.prevent="submit(true)">
      <el-form-item label="邮箱"
        ><el-input v-model.trim="email" type="email" autocomplete="email"
      /></el-form-item>
      <el-button :disabled="busy" @click="submit(false)"
        >发送重置邮件</el-button
      >
      <el-form-item label="邮件凭据"
        ><el-input
          v-model.trim="code"
          type="password"
          autocomplete="one-time-code"
      /></el-form-item>
      <el-form-item label="新密码（8 至 64 个字符，最多 72 字节）"
        ><el-input v-model="next" type="password" autocomplete="new-password"
      /></el-form-item>
      <el-button native-type="submit" type="primary" :loading="busy"
        >重置密码</el-button
      >
      <p role="status">{{ info }}</p>
      <RouterLink to="/login">返回登录</RouterLink></el-form
    ></el-card
  >
</template>
