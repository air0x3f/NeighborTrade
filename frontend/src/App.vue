<script setup lang="ts">
import PersonLink from "./components/PersonLink.vue";
import { unreadCounter, unreadPolling } from "./core/unread";
import { ref, watch, onMounted, onBeforeUnmount } from "vue";
import { useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import { auth, hasRole, logout } from "./core/auth";
import { api } from "./core/api";
import { router } from "./core/router";
const route = useRoute(),
  menu = ref(false),
  unread = ref(0);
const syncUnread = unreadCounter(
  () => api<number>("/api/my/notifications/unread-count"),
  (total) => {
    unread.value = total;
  },
);
const polling = unreadPolling(syncUnread);
function refreshUnread() {
  polling.refresh(hasRole("USER"), document.hidden);
}
watch(() => hasRole("USER") && auth.user?.id, refreshUnread, { flush: "sync" });
const after = router.afterEach(() => {
  menu.value = false;
  refreshUnread();
});
function signOut() {
  logout();
  void router.push("/");
  ElMessage.success("已退出登录");
}
function expired(event: Event) {
  const next = route.fullPath;
  logout();
  if (!(event instanceof CustomEvent && event.detail?.silent))
    ElMessage.warning("登录已过期，请重新登录");
  if (route.meta.roles || route.meta.auth)
    void router.replace({ path: "/login", query: { next } });
}
onMounted(() => {
  document.addEventListener("visibilitychange", refreshUnread);
  window.addEventListener("nt-session-expired", expired);
  window.addEventListener("nt-notice-read", refreshUnread);
  refreshUnread();
});
onBeforeUnmount(() => {
  after();
  document.removeEventListener("visibilitychange", refreshUnread);
  polling.stop();
  void syncUnread(false);
  window.removeEventListener("nt-session-expired", expired);
  window.removeEventListener("nt-notice-read", refreshUnread);
});
</script>
<template>
  <div class="app-shell">
    <button
      v-if="menu"
      class="nav-scrim"
      aria-label="关闭菜单"
      @click="menu = false"
    ></button>
    <aside class="sidebar" :class="{ open: menu }">
      <RouterLink to="/" class="brand"
        ><span class="brand-symbol">邻</span
        ><span
          ><strong>邻里易物</strong><small>NEIGHBORTRADE</small></span
        ></RouterLink
      >
      <p class="nav-caption">发现与流转</p>
      <nav aria-label="主导航">
        <RouterLink to="/" class="nav-item"
          ><span class="nav-icon">▦</span>商品大厅</RouterLink
        >
        <template v-if="hasRole('USER')">
          <RouterLink to="/my/products" class="nav-item"
            ><span class="nav-icon">▤</span>我的发布</RouterLink
          >
          <RouterLink to="/favorites" class="nav-item"
            ><span class="nav-icon">♡</span>我的收藏</RouterLink
          >
          <RouterLink to="/footprints" class="nav-item"
            ><span class="nav-icon">◷</span>浏览足迹</RouterLink
          >
          <RouterLink to="/trades" class="nav-item"
            ><span class="nav-icon">◇</span>预约与交易</RouterLink
          >
          <RouterLink to="/exchanges" class="nav-item"
            ><span class="nav-icon">⇄</span>我的换物</RouterLink
          >
          <RouterLink to="/trade-coordination" class="nav-item"
            ><span class="nav-icon" aria-hidden="true">▥</span
            >候补与交接</RouterLink
          >
          <RouterLink to="/messages" class="nav-item"
            ><span class="nav-icon">✉</span>消息中心<span
              v-if="unread"
              class="count-badge"
              >{{ unread }}</span
            ></RouterLink
          >
          <RouterLink to="/social" class="nav-item">关注动态</RouterLink>
          <RouterLink to="/reviews" class="nav-item"
            ><span class="nav-icon">☆</span>我的评价</RouterLink
          >
        </template>
        <template v-if="hasRole('AUDITOR', 'ADMIN')"
          ><p class="nav-caption">审核与管理</p>
          <RouterLink to="/moderation" class="nav-item">社区审核</RouterLink>
          <RouterLink to="/audit" class="nav-item"
            ><span class="nav-icon">✓</span>商品审核</RouterLink
          ></template
        >
        <RouterLink
          v-if="hasRole('ADMIN')"
          to="/platform/review"
          class="nav-item"
          ><span class="nav-icon">▧</span>取消审查队列</RouterLink
        >
        <RouterLink
          v-if="hasRole('USER', 'ADMIN')"
          to="/governance"
          class="nav-item"
          ><span class="nav-icon">▧</span>帮助与平台处理</RouterLink
        >
        <RouterLink to="/assistant" class="nav-item"
          ><span class="nav-icon" aria-hidden="true">✦</span>AI 助手</RouterLink
        >
        <RouterLink v-if="auth.user" to="/account" class="nav-item"
          ><span class="nav-icon">◉</span>我的账户</RouterLink
        >
      </nav>
      <div class="sidebar-note">
        <span class="note-leaf">✳</span><strong>旧物有新去处</strong>
        <p>把物品交给需要的人，<br />让每一次交接都有约定。</p>
      </div>
      <div class="sidebar-footer">闲置物品 · 认真交接</div>
    </aside>
    <div class="workspace">
      <header class="topbar">
        <div class="topbar-left">
          <button
            class="mobile-menu"
            aria-label="打开菜单"
            @click="menu = !menu"
          >
            ☰</button
          ><span class="breadcrumb"
            >邻里易物 <span>/</span>
            <strong>{{ route.meta.title }}</strong></span
          >
        </div>
        <div class="header-actions">
          <RouterLink
            v-if="hasRole('USER')"
            to="/publish"
            class="quiet-link desktop-only"
            >发布闲置</RouterLink
          >
          <template v-if="auth.user"
            ><RouterLink to="/account" class="user-chip"
              ><PersonLink
                :id="auth.user.id"
                :fallback="auth.user.displayName"
                only /></RouterLink
            ><button class="text-button" @click="signOut">
              退出
            </button></template
          >
          <template v-else
            ><RouterLink to="/login" class="quiet-link">登录</RouterLink
            ><RouterLink to="/register" class="button-link small"
              >注册</RouterLink
            ></template
          >
        </div>
      </header>
      <main class="main-content">
        <RouterView
          :key="
            (route.meta.roles || route.meta.auth
              ? 'private'
              : auth.user?.id || 'guest') +
            ':' +
            route.fullPath
          "
        />
      </main>
      <footer class="page-footer">
        <span>NeighborTrade · 邻里易物</span
        ><span>让闲置流转，让约定被看见。</span>
      </footer>
    </div>
  </div>
</template>
