<script setup lang="ts">
import PersonalHub from "../components/PersonalHub.vue";
import PersonLink from "../components/PersonLink.vue";
import { onMounted, ref, computed, reactive } from "vue";
import { auth, hasRole } from "../core/auth";
import { api } from "../core/api";
import type { RatingSummary } from "../core/models";
const summary = ref<RatingSummary | null>(null);
const credit = ref<{
  currentViolations: number;
  historicalDecisions: number;
  activePunishments: number;
} | null>(null);
onMounted(async () => {
  try {
    credit.value = await api("/api/auth/credit");
  } catch {}
});
const profile = reactive({
    displayName: auth.user?.displayName || "",
    bio: "",
  }),
  saving = ref(false),
  profileMessage = ref("");
async function saveProfile() {
  saving.value = true;
  try {
    await api("/api/auth/profile", "PUT", profile);
    if (auth.user) auth.user.displayName = profile.displayName;
    profileMessage.value = "资料已保存";
  } catch (e) {
    profileMessage.value = e instanceof Error ? e.message : "资料保存失败";
  } finally {
    saving.value = false;
  }
}
onMounted(async () => {
  try {
    Object.assign(profile, await api("/api/auth/profile"));
  } catch {
    profileMessage.value = "个人资料暂不可用，请刷新重试";
  }
});
const distribution = computed(() =>
  summary.value
    ? [
        summary.value.fiveStarCount,
        summary.value.fourStarCount,
        summary.value.threeStarCount,
        summary.value.twoStarCount,
        summary.value.oneStarCount,
      ]
    : [],
);
const roleNames: Record<string, string> = {
  USER: "交易用户",
  AUDITOR: "商品审核员",
  ADMIN: "管理员",
};
onMounted(async () => {
  if (auth.user)
    try {
      summary.value = await api<RatingSummary>(
        "/api/users/" + auth.user.id + "/review-summary",
      );
    } catch {}
});
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">个人空间</span>
    <h1>我的账户</h1>
    <p>查看账户身份和交易评价。</p>
  </div>
  <section v-if="auth.user" class="panel profile-panel">
    <PersonLink
      :id="auth.user.id"
      :fallback="auth.user.displayName"
      large
      only
    />
    <div>
      <h2>{{ auth.user.displayName }}</h2>
      <p class="muted">用户名：{{ auth.user.username }}</p>
      <div class="button-row">
        <el-tag v-for="role in auth.user.roles" :key="role" effect="plain">{{
          roleNames[role] || role
        }}</el-tag>
      </div>
    </div>
  </section>
  <RouterLink
    v-if="auth.user?.roles.includes('USER')"
    class="button-link"
    to="/chat?tab=settings"
    >消息隐私、黑名单与快捷回复</RouterLink
  ><PersonalHub v-if="hasRole('USER')" @saved="profile.displayName = $event" />
  <div v-if="summary" class="stat-grid">
    <section class="panel">
      <span class="muted">收到的交易评价</span
      ><strong class="stat-number">{{ summary.totalCount }}</strong
      ><span>条评价</span>
    </section>
    <section class="panel">
      <span class="muted">平均评分</span
      ><strong class="stat-number">{{
        summary.averageRating == null
          ? "—"
          : Number(summary.averageRating).toFixed(1)
      }}</strong
      ><span>{{ summary.totalCount ? "满分 5 分" : "暂无评分" }}</span>
    </section>
  </div>
  <section v-if="summary" class="panel section-gap">
    <h2>收到的评分分布</h2>
    <p class="small-note">按已完成交易的真实评价即时汇总，不展示评价正文。</p>
    <div
      v-for="(count, index) in distribution"
      :key="index"
      class="rating-distribution"
    >
      <span>{{ 5 - index }} 星</span>
      <progress
        :value="count"
        :max="Math.max(1, summary.totalCount)"
        :aria-label="`${5 - index}星评价${count}条`"
      ></progress>
      <strong>{{ count }}</strong>
    </div>
    <p v-if="!summary.totalCount" class="muted section-gap">暂无评价数据。</p>
  </section>
  <section v-if="credit" class="panel section-gap">
    <h2>本人的平台信用记录</h2>
    <p>
      当前有效违规决定：{{ credit.currentViolations }}条；当前生效处罚记录：{{
        credit.activePunishments
      }}条；历史责任决定：{{ credit.historicalDecisions }}条。
    </p>
    <p class="small-note">
      按每个案件针对本人的最新责任决定汇总，申诉或复审变更后即时反映；历史决定仍保留。此处仅本人可见，不公开案件材料。
    </p>
    <RouterLink to="/governance" class="button-link secondary"
      >查看依据、处罚与申诉</RouterLink
    >
  </section>
  <section class="panel section-gap">
    <h2>账户私人资料</h2>
    <el-form label-position="top" @submit.prevent="saveProfile"
      ><el-form-item v-if="!hasRole('USER')" label="昵称"
        ><el-input
          v-model="profile.displayName"
          maxlength="100" /></el-form-item
      ><el-form-item label="私人简介（仅自己可见）"
        ><el-input
          v-model="profile.bio"
          type="textarea"
          maxlength="500"
          show-word-limit /></el-form-item
      ><el-button type="primary" native-type="submit" :loading="saving"
        >保存私人资料</el-button
      >
      <p v-if="profileMessage">{{ profileMessage }}</p></el-form
    >
  </section>
  <section class="panel section-gap">
    <h2>常用入口</h2>
    <div class="button-row">
      <RouterLink to="/account/access" class="button-link secondary"
        >账户状态与可用功能</RouterLink
      >
      <template v-if="hasRole('USER')"
        ><RouterLink to="/my/products" class="button-link"
          >管理我的发布</RouterLink
        >
        <RouterLink to="/favorites" class="button-link secondary"
          >我的收藏</RouterLink
        >
        <RouterLink to="/footprints" class="button-link secondary"
          >浏览足迹与隐私</RouterLink
        >
        <RouterLink to="/analytics" class="button-link secondary"
          >商品数据分析</RouterLink
        ><RouterLink to="/trades" class="button-link secondary"
          >查看我的交易</RouterLink
        ></template
      ><RouterLink
        v-if="hasRole('AUDITOR', 'ADMIN')"
        to="/audit"
        class="button-link"
        >进入商品审核</RouterLink
      >
    </div>
  </section>
</template>
