<script setup lang="ts">
import ContactLink from "../components/ContactLink.vue";
import { auth } from "../core/auth";

import { ref, onMounted, reactive } from "vue";
import { api, query } from "../core/api";
import { date, errorText, money, statuses } from "../core/display";
import type { Page, Reservation } from "../core/models";
import StateTag from "../components/StateTag.vue";
const rows = ref<Reservation[]>([]),
  page = ref(1),
  total = ref(0),
  busy = ref(false),
  error = ref(""),
  filter = reactive({ role: "ALL", status: "" });
import { latestRequest } from "../core/latest";
const beginLoad = latestRequest();
async function load() {
  const current = beginLoad();
  busy.value = true;
  try {
    const result = await api<Page<Reservation>>(
      "/api/my/reservations" +
        query({ ...filter, page: page.value - 1, size: 12 }),
    );
    if (!current()) return;
    rows.value = result.content;
    total.value = result.totalElements;
    error.value = "";
  } catch (e) {
    if (current()) error.value = errorText(e);
  } finally {
    if (current()) busy.value = false;
  }
}
function search() {
  page.value = 1;
  void load();
}
onMounted(load);
</script>
<template>
  <div class="page-heading">
    <div>
      <span class="eyebrow">让交接有条理</span>
      <h1>预约与交易</h1>
      <p>查看响应、协商约定，并在实际交接后确认完成。</p>
    </div>
  </div>
  <div class="filter-panel small-filters">
    <el-select v-model="filter.role" aria-label="交易身份" @change="search"
      ><el-option label="全部身份" value="ALL" /><el-option
        label="我预约的"
        value="BUYER" /><el-option label="我卖出的" value="SELLER" /></el-select
    ><el-select
      v-model="filter.status"
      clearable
      placeholder="全部状态"
      aria-label="交易状态"
      @change="search"
      ><el-option
        v-for="s in [
          'PENDING',
          'ACCEPTED',
          'CANCEL_PENDING',
          'PLATFORM_REVIEW',
          'COMPLETED',
          'CANCELLED',
          'REJECTED',
          'EXPIRED',
          'FORCE_TERMINATED',
        ]"
        :key="s"
        :label="statuses[s]"
        :value="s" /></el-select
    ><el-button @click="load" :loading="busy">刷新列表</el-button>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <section v-loading="busy" class="panel section-gap">
    <RouterLink
      v-for="row in rows"
      :key="row.id"
      :to="'/trades/' + row.id"
      class="trade-row"
      ><div class="trade-row-symbol">物</div>
      <div class="trade-row-content">
        <ContactLink
          :peer="row.buyerId === auth.user?.id ? row.sellerId : row.buyerId"
          :trade="row.id"
          label="联系对方"
        />
        <h3>{{ row.productTitle }}</h3>
        <p>
          {{ row.buyerDisplayName }} 与 {{ row.sellerDisplayName }} ·
          {{ date(row.createdAt) }}
        </p>
      </div>
      <strong>¥{{ money(row.productPrice) }}</strong
      ><StateTag :value="row.status" /><span class="quiet-link"
        >查看交易</span
      ></RouterLink
    ><el-empty
      v-if="!rows.length && !busy"
      description="暂无预约，去商品大厅发现一件好物吧"
    />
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
