<script setup lang="ts">
import { ref, onMounted } from "vue";
import { api, query } from "../core/api";
import { date, errorText } from "../core/display";
import type { Page, Review } from "../core/models";
const direction = ref("RECEIVED"),
  items = ref<Review[]>([]),
  page = ref(1),
  total = ref(0),
  loading = ref(false),
  error = ref("");
async function load() {
  loading.value = true;
  error.value = "";
  try {
    const r = await api<Page<Review>>(
      "/api/my/reviews" +
        query({ direction: direction.value, page: page.value - 1, size: 12 }),
    );
    items.value = r.content;
    total.value = r.totalElements;
  } catch (e) {
    error.value = errorText(e);
  } finally {
    loading.value = false;
  }
}
function change() {
  page.value = 1;
  void load();
}
onMounted(load);
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">每一次认真交接</span>
    <h1>我的评价</h1>
    <p>交易完成后，双方可以各自提交一次评价。</p>
  </div>
  <el-radio-group v-model="direction" class="section-gap" @change="change"
    ><el-radio-button value="RECEIVED">收到的评价</el-radio-button
    ><el-radio-button value="SENT">发出的评价</el-radio-button></el-radio-group
  ><el-alert v-if="error" :title="error" type="error" :closable="false" />
  <section v-loading="loading" class="panel">
    <article v-for="r in items" :key="r.id" class="review-row">
      <el-rate :model-value="r.rating" disabled />
      <p class="prose">{{ r.content || "未填写文字评价" }}</p>
      <div class="row-between">
        <small class="muted">{{ date(r.createdAt) }}</small><RouterLink
          :to="'/trades/' + r.reservationId"
          class="quiet-link"
          >查看对应交易</RouterLink
        >
      </div>
    </article>
    <el-empty v-if="!loading && !items.length" description="还没有评价记录" />
  </section>
  <el-pagination
    prev-text="上一页"
    next-text="下一页"
    v-if="total > 12"
    v-model:current-page="page"
    :total="total"
    :page-size="12"
    layout="prev,pager,next,total"
    @current-change="load"
  />
</template>
