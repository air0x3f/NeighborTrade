<script setup lang="ts">
import { onMounted, ref } from "vue";
import { api } from "../core/api";
const access = ref<{
  status: string;
  restrictedScopes: string[];
  limitedAccount: boolean;
  canPublish: boolean;
  canTrade: boolean;
  canCommunicate: boolean;
} | null>(null);
const error = ref("");
const statusNames: Record<string, string> = {
  ACTIVE: "正常",
  SUSPENDED: "暂时受限",
  BANNED: "永久受限",
  DEACTIVATED: "已停用",
};
const names: Record<string, string> = {
  ACCOUNT: "账户交易功能",
  LOGIN: "账户交易功能",
  ALL: "全部交易功能",
  LISTING: "商品发布与管理",
  TRADING: "预约与交易",
  COMMUNICATION: "交流功能",
};
onMounted(async () => {
  try {
    access.value = await api("/api/auth/access");
  } catch (e) {
    error.value = e instanceof Error ? e.message : "读取账户状态失败";
  }
});
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">账户权限</span>
    <h1>账户状态与可用功能</h1>
    <p>
      账户限制期间，你仍可以登录、阅读通知及查看本人历史。实际操作权限由服务器实时核验。
    </p>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <section v-if="access" class="panel">
    <h2>
      {{ access.limitedAccount ? "当前处于有限访问状态" : "账户功能状态" }}
    </h2>
    <p>账户状态：{{ statusNames[access.status] || access.status }}</p>
    <p v-if="access.restrictedScopes.length">
      当前有效限制：{{
        access.restrictedScopes.map((s) => names[s] || s).join("、")
      }}
    </p>
    <p>
      发布与管理商品：{{ access.canPublish ? "可用" : "受限" }}；预约与交易：{{
        access.canTrade ? "可用" : "受限"
      }}。
    </p>
    <p class="small-note">
      临时限制按生效和结束时间判断，尚未生效或已到期的处罚不会继续阻止交易。永久限制不会自动到期。
    </p>
    <div class="button-row section-gap">
      <RouterLink class="button-link" to="/messages">查看通知</RouterLink>
      <RouterLink class="button-link secondary" to="/trades"
        >查看本人交易历史</RouterLink
      >
      <RouterLink class="button-link secondary" to="/reviews"
        >查看本人评价历史</RouterLink
      >
    </div>
    <RouterLink class="button-link secondary" to="/governance"
      >案件、证据与申诉</RouterLink
    >
  </section>
</template>
