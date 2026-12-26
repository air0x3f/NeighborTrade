<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { api } from "../core/api";
import { login, safeReturnPath } from "../core/auth";
import { errorText, passwordIssue } from "../core/display";
const route = useRoute(),
  router = useRouter(),
  register = computed(() => route.path === "/register"),
  busy = ref(false),
  error = ref("");
const form = reactive({
  identifier: "",
  username: "",
  displayName: "",
  email: "",
  phone: "",
  password: "",
  confirm: "",
});
async function submit() {
  if (busy.value) return;
  error.value = "";
  const issue = passwordIssue(form.password);
  if (issue) {
    error.value = issue;
    return;
  }
  if (register.value) {
    if (!/^[A-Za-z0-9_]{3,50}$/.test(form.username)) {
      error.value = "用户名需3—50位字母、数字或下划线";
      return;
    }
    if (
      !form.displayName.trim() ||
      (!form.email.trim() && !form.phone.trim())
    ) {
      error.value = "请填写昵称，以及邮箱或手机号";
      return;
    }
    if (form.password !== form.confirm) {
      error.value = "两次密码不一致";
      return;
    }
  }
  busy.value = true;
  try {
    if (register.value) {
      await api("/api/auth/register", "POST", {
        username: form.username,
        displayName: form.displayName,
        email: form.email.trim() || null,
        phone: form.phone.trim() || null,
        password: form.password,
      });
      await login(form.username, form.password);
      ElMessage.success("注册成功");
    } else await login(form.identifier, form.password);
    form.password = "";
    form.confirm = "";
    await router.replace(safeReturnPath(route.query.next));
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section class="auth-layout">
    <div class="auth-story">
      <span class="eyebrow">邻里易物</span>
      <h1>物品可以闲置，<br />生活不必浪费。</h1>
      <p>
        把不再需要的物品，交给正需要的人。<br />清楚描述、认真约定、安心交接。
      </p>
      <div class="auth-story-mark">旧物<span>新生</span></div>
    </div>
    <div class="panel auth-panel">
      <span class="eyebrow">{{
        register ? "开始你的流转之旅" : "欢迎回来"
      }}</span>
      <h2>{{ register ? "创建账户" : "登录邻里易物" }}</h2>
      <p class="muted">
        {{
          register
            ? "注册后即可发布闲置、预约物品与管理交易。"
            : "查看你的物品、预约和交接安排。"
        }}
      </p>
      <el-alert
        v-if="error"
        :title="error"
        type="error"
        :closable="false"
        show-icon
      />
      <el-form label-position="top" @submit.prevent="submit"
        ><template v-if="register"
          ><el-form-item label="用户名" required
            ><el-input
              v-model="form.username"
              autocomplete="username"
              placeholder="字母、数字或下划线"
              maxlength="50" /></el-form-item
          ><el-form-item label="昵称" required
            ><el-input
              v-model="form.displayName"
              placeholder="交易时向对方展示的称呼"
              maxlength="100" /></el-form-item
          ><el-form-item label="邮箱"
            ><el-input
              v-model="form.email"
              type="email"
              autocomplete="email"
              placeholder="邮箱或手机号至少填写一项" /></el-form-item
          ><el-form-item label="手机号"
            ><el-input
              v-model="form.phone"
              autocomplete="tel"
              placeholder="可选" /></el-form-item></template
        ><el-form-item v-else label="用户名 / 邮箱 / 手机号" required
          ><el-input
            v-model="form.identifier"
            autocomplete="username"
            placeholder="请输入你的账号" /></el-form-item
        ><el-form-item label="密码" required
          ><el-input
            v-model="form.password"
            type="password"
            show-password
            :autocomplete="register ? 'new-password' : 'current-password'"
            placeholder="8—64个字符，最多72字节" /></el-form-item
        ><el-form-item v-if="register" label="再次输入密码" required
          ><el-input
            v-model="form.confirm"
            type="password"
            show-password
            autocomplete="new-password" /></el-form-item
        ><el-button
          type="primary"
          native-type="submit"
          :loading="busy"
          class="full-width"
          >{{ register ? "注册并登录" : "登录" }}</el-button
        ></el-form
      >
      <p class="auth-switch" v-if="!register">
        <RouterLink to="/recover">忘记密码</RouterLink>
      </p>
      <p class="auth-switch">
        {{ register ? "已有账户？" : "还没有账户？"
        }}<RouterLink
          :to="{ path: register ? '/login' : '/register', query: route.query }"
          >{{ register ? "去登录" : "注册新账户" }}</RouterLink
        >
      </p>
    </div>
  </section>
</template>
