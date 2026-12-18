<script setup lang="ts">
import { ref, onMounted } from "vue";
import { ElMessageBox, ElMessage } from "element-plus";
import { api, query } from "../core/api";
import { hasRole } from "../core/auth";
import { date, errorText } from "../core/display";
import type { Page } from "../core/models";
import type { Detail } from "../core/community";
import AvatarPreview from "../components/AvatarPreview.vue";
import PersonLink from "../components/PersonLink.vue";
import ReviewCard from "../components/ReviewCard.vue";
interface Item {
  id: string;
  userId: string;
  createdAt: string;
  reviewId: string;
  revieweeId: string;
  detail: Detail;
}
const mode = ref("avatars"),
  rows = ref<Item[]>([]),
  page = ref(1),
  total = ref(0),
  busy = ref(false),
  error = ref("");
const endpoint = () =>
  mode.value === "avatars" ? "/api/moderation/avatars" : "/api/admin/reviews";
let seq = 0;
async function load(reset = false) {
  const key = ++seq;
  if (reset) page.value = 1;
  busy.value = true;
  error.value = "";
  try {
    const data = await api<Page<Item>>(
      endpoint() + query({ page: page.value - 1 }),
    );
    if (key === seq) {
      rows.value = data.content;
      total.value = data.totalElements;
      if (!rows.value.length && page.value > 1) await load(true);
    }
  } catch (e) {
    error.value = errorText(e);
  } finally {
    if (key === seq) busy.value = false;
  }
}
async function decide(row: Item, approved = false) {
  const avatar = mode.value === "avatars",
    path = endpoint() + (avatar ? "/" + row.id : "/" + row.reviewId + "/hide");
  let reason = "";
  if (approved) {
    if (
      !(await ElMessageBox.confirm("通过后将公开新头像。", "通过审核").catch(
        () => false,
      ))
    )
      return;
  } else {
    const v = await ElMessageBox.prompt(
      avatar
        ? "请说明未通过原因。"
        : "隐藏正文及互动，保留有效评分。请说明原因。",
      "处理意见",
      {
        inputValidator: (t: string) =>
          (!!t?.trim() && t.length <= 300) || "请填写 1 至 300 字",
      },
    ).catch(() => null);
    if (!v) return;
    reason = v.value;
  }
  busy.value = true;
  try {
    await api(path, "PUT", avatar ? { approved, reason } : { text: reason });
    ElMessage.success("处理完成");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
onMounted(() => load());
</script>
<template>
  <h1>社区审核</h1>
  <el-tabs v-model="mode" @tab-change="load(true)"
    ><el-tab-pane label="待审核头像" name="avatars" /><el-tab-pane
      v-if="hasRole('ADMIN')"
      label="公开评价治理"
      name="reviews"
  /></el-tabs>
  <div class="nt-stack">
    <el-button @click="load()" :loading="busy">刷新列表</el-button>
    <el-alert v-if="error" type="error" :title="error" /><el-skeleton
      v-else-if="busy"
      animated
    /><el-empty v-else-if="!rows.length" description="暂无记录" />
    <template v-else
      ><section
        class="panel nt-line"
        v-for="r in rows"
        :key="r.id || r.reviewId"
      >
        <template v-if="mode === 'avatars'"
          ><AvatarPreview :owner="r.userId" :id="r.id" /><PersonLink
            :id="r.userId"
          /><small>{{ date(r.createdAt) }}</small>
          <el-button type="primary" @click="decide(r, true)">通过</el-button
          ><el-button @click="decide(r)">拒绝</el-button></template
        >
        <template v-else
          ><PersonLink :id="r.revieweeId" /><ReviewCard
            :detail="r.detail"
          /><el-button @click="decide(r)">隐藏正文</el-button></template
        >
      </section></template
    >
    <el-pagination
      v-if="total > 12"
      v-model:current-page="page"
      :page-size="12"
      :total="total"
      layout="prev,pager,next"
      @current-change="load()"
    />
  </div>
</template>
