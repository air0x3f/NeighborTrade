<script setup lang="ts">
import { counts, online } from "../core/chat";
import { useRoute } from "vue-router";
const route = useRoute();
const tabs = {
  chat: "私聊",
  all: "全部通知",
  trade: "交易",
  offer: "议价与需求",
  social: "互动",
  price: "降价",
  review: "评价",
  system: "系统与平台",
};
</script>
<template>
  <section class="im-nav">
    <div>
      <h1>消息中心</h1>
      <span class="im-live" :class="{ ready: online === '实时在线' }">{{
        online
      }}</span>
    </div>
    <nav aria-label="消息分类">
      <RouterLink
        v-for="(title, k) in tabs"
        :key="k"
        :class="{
          chosen:
            k === 'chat'
              ? route.path === '/chat' && !route.query.tab
              : route.path === '/messages' &&
                (route.query.group || 'all') === k,
        }"
        :to="
          k === 'chat'
            ? '/chat'
            : k === 'all'
              ? '/messages'
              : '/messages?group=' + k
        "
        >{{ title }}<b v-if="counts[k]">{{ counts[k] }}</b></RouterLink
      ><RouterLink
        to="/chat?tab=reports"
        :class="{ chosen: route.query.tab === 'reports' }"
        >我的举报</RouterLink
      ><RouterLink
        to="/chat?tab=settings"
        :class="{ chosen: route.query.tab === 'settings' }"
        >私聊设置</RouterLink
      >
    </nav>
  </section>
</template>
