<script setup lang="ts">
import { useRoute } from "vue-router";
import { auth } from "../core/auth";
import MembersPanel from "../components/MembersPanel.vue";
import SocialProducts from "../components/SocialProducts.vue";
const tab = useRoute().query.tab;
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">我的关注</span>
    <h1>
      {{
        tab === "fans"
          ? "我的粉丝"
          : tab === "following"
            ? "我的关注"
            : "关注动态"
      }}
    </h1>
    <p>上新提醒可按卖家设置，关注不会自动收藏商品。</p>
  </div>
  <div class="nt-stack">
    <nav class="nt-links">
      <RouterLink to="/social">关注动态</RouterLink
      ><RouterLink to="/social?tab=following">我的关注</RouterLink
      ><RouterLink to="/social?tab=fans">我的粉丝</RouterLink>
    </nav>
    <section
      class="panel"
      v-if="auth.user && (tab === 'fans' || tab === 'following')"
    >
      <MembersPanel :owner="auth.user.id" :fans="tab === 'fans'" />
    </section>
    <SocialProducts v-else />
  </div>
</template>
