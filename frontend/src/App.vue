<script setup lang="ts">
import { connect, counts, myPrefs } from "./core/chat";
import "./chat.css";
import PersonLink from "./components/PersonLink.vue";
import { unreadCounter, unreadPolling } from "./core/unread";
import { nextTick, ref, watch, onMounted, onBeforeUnmount } from "vue";
import { useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import { auth, hasRole, logout } from "./core/auth";
import { api } from "./core/api";
import { router } from "./core/router";
const route = useRoute(),
  menu = ref(false),
  unread = ref(0);
import "./trading.css";
const pendingDeals = ref(0);
let unreadRequest = 0;
function alertPrivate(e: Event) {
  if (!auth.user || !myPrefs.value?.alerts) return;
  ElMessage.info({
    message: (e as CustomEvent<string>).detail,
    grouping: true,
  });
  if (myPrefs.value.sound && typeof AudioContext !== "undefined") {
    const ctx = new AudioContext(),
      oscillator = ctx.createOscillator(),
      gain = ctx.createGain();
    oscillator.frequency.value = 540;
    gain.gain.value = 0.05;
    oscillator.connect(gain);
    gain.connect(ctx.destination);
    oscillator.start();
    oscillator.stop(ctx.currentTime + 0.11);
    window.setTimeout(() => void ctx.close(), 500);
  }
}
const syncUnread = unreadCounter(
  async () => {
    const user = auth.user?.id,
      request = ++unreadRequest;
    try {
      void api<number>("/api/negotiations/pending")
        .then((n) => {
          if (request === unreadRequest && user === auth.user?.id)
            pendingDeals.value = n;
        })
        .catch(() => {});
      const summary = await api<Record<string, number>>("/api/chat/unread");
      if (request === unreadRequest && user === auth.user?.id)
        counts.value = {
          ...summary,
          all:
            Object.values(summary).reduce((sum, n) => sum + n, 0) -
            summary.chat!,
        };
      return Object.values(summary).reduce((sum, n) => sum + n, 0);
    } catch {
      return (
        (await api<number>("/api/my/notifications/unread-count")) +
        (counts.value.chat || 0)
      );
    }
  },
  (total) => {
    unread.value = total;
  },
);
const polling = unreadPolling(syncUnread);
// A single socket batch can emit both nt-chat and nt-notice-read.
let noticeTimer = 0;
function queueUnread() {
  if (!noticeTimer) noticeTimer = window.setTimeout(refreshUnread, 800);
}
function refreshUnread() {
  window.clearTimeout(noticeTimer);
  noticeTimer = 0;
  if (!hasRole("USER")) pendingDeals.value = 0;
  polling.refresh(hasRole("USER"), document.hidden);
}
watch(() => hasRole("USER") && auth.user?.id, refreshUnread, { flush: "sync" });
watch(
  () => (hasRole("USER") ? auth.user?.id : undefined),
  (id, _, cleanup) => cleanup(connect(id)),
  { immediate: true, flush: "sync" },
);
const after = router.afterEach(() => {
  menu.value = false;
  refreshUnread();
});
let channel: BroadcastChannel | undefined;
function recheck() {
  if (auth.user) void api("/api/auth/me").catch(() => {});
}
async function signOut() {
  const current = auth.user;
  try {
    await api("/api/safety/logout", "POST");
  } catch {
    ElMessage.warning("未确认服务端退出，请在安全中心核对设备。");
  }
  if (auth.user !== current) return;
  channel?.postMessage("recheck");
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
  if (typeof BroadcastChannel !== "undefined") {
    channel = new BroadcastChannel("nt-safety");
    channel.onmessage = recheck;
  }
  window.addEventListener("focus", recheck);
  document.addEventListener("visibilitychange", refreshUnread);
  window.addEventListener("nt-session-expired", expired);
  window.addEventListener("nt-notice-read", queueUnread);
  window.addEventListener("nt-chat", queueUnread);
  window.addEventListener("nt-chat-alert", alertPrivate);
  refreshUnread();
});
onBeforeUnmount(() => {
  channel?.close();
  window.removeEventListener("focus", recheck);
  after();
  document.removeEventListener("visibilitychange", refreshUnread);
  window.clearTimeout(noticeTimer);
  polling.stop();
  void syncUnread(false);
  window.removeEventListener("nt-session-expired", expired);
  window.removeEventListener("nt-notice-read", queueUnread);
  window.removeEventListener("nt-chat", queueUnread);
  window.removeEventListener("nt-chat-alert", alertPrivate);
});
const content = ref<HTMLElement>();
const menuButton = ref<HTMLButtonElement>();
const navigation = ref<HTMLElement>();
async function toggleMenu() {
  menu.value = !menu.value;
  await nextTick();
  if (!menu.value) {
    menuButton.value?.focus();
    return;
  }
  // Wait for the closed drawer's visibility style to be released.
  requestAnimationFrame(() => {
    if (menu.value) navigation.value?.querySelector("a")?.focus();
  });
}
</script>
<template>
  <div class="app-shell" @keydown.esc="menu && toggleMenu()">
    <a class="skip-link" href="#page-content" @click.prevent="content?.focus()"
      >跳至正文</a
    >
    <button
      v-if="menu"
      class="nav-scrim"
      aria-label="关闭菜单"
      @click="menu = false"
    ></button>
    <aside
      id="navigation"
      ref="navigation"
      class="sidebar"
      :class="{ open: menu }"
    >
      <RouterLink to="/" class="brand"
        ><span class="brand-symbol">邻</span
        ><span
          ><strong>邻里易物</strong><small>NEIGHBORTRADE</small></span
        ></RouterLink
      >
      <p class="nav-caption">发现与流转</p>
      <nav aria-label="主导航">
        <RouterLink
          v-if="hasRole('ADMIN', 'AUDITOR', 'OPERATOR')"
          class="nav-item"
          to="/operations"
          >运营工作台</RouterLink
        >
        <RouterLink v-if="hasRole('USER')" class="nav-item" to="/my/reports"
          >我的举报</RouterLink
        >
        <RouterLink class="nav-item" to="/demands"
          ><span class="nav-icon">◎</span>求购与求换</RouterLink
        >
        <RouterLink to="/" class="nav-item"
          ><span class="nav-icon">▦</span>商品大厅</RouterLink
        >
        <RouterLink class="nav-item" to="/spaces"
          ><span class="nav-icon">◎</span>社区与附近</RouterLink
        >
        <template v-if="hasRole('USER')">
          <RouterLink class="nav-item" to="/negotiations"
            ><span class="nav-icon">⇄</span>议价中心
            <small v-if="pendingDeals" class="deal-tag">{{
              pendingDeals
            }}</small></RouterLink
          >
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
          <RouterLink to="/chat" class="nav-item"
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
          <RouterLink
            v-if="hasRole('ADMIN')"
            to="/chat-reports"
            class="nav-item"
            >聊天举报</RouterLink
          >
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
        <RouterLink v-if="auth.user" to="/safety" class="nav-item"
          ><span class="nav-icon">◇</span>安全与隐私</RouterLink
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
            ref="menuButton"
            aria-controls="navigation"
            :aria-expanded="menu"
            :aria-label="menu ? '关闭菜单' : '打开菜单'"
            @click="toggleMenu"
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
      <main id="page-content" ref="content" class="main-content" tabindex="-1">
        <RouterView
          :key="
            (auth.user?.id || 'guest') +
            ':' +
            (route.path === '/operations' || route.path === '/my/reports'
              ? route.path + ':' + auth.user?.id
              : route.path === '/spaces'
                ? route.path
                : route.fullPath)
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
