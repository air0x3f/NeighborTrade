<script setup lang="ts">
import { ref, onMounted } from "vue";
import { api, query } from "../core/api";
import { chatError } from "../core/chat";
import type { Product, Page } from "../core/models";
import { tradePrice } from "../core/display";
const emit = defineEmits<{ select: [string] }>();
const current = ref("public"),
  items = ref<(Product & { productId?: string })[]>([]),
  q = ref(""),
  page = ref(0),
  total = ref(0),
  busy = ref(false),
  error = ref("");
let run = 0;
async function load(n = 0) {
  const seq = ++run;
  busy.value = true;
  error.value = "";
  try {
    const path =
      current.value === "public"
        ? "/api/products"
        : current.value === "mine"
          ? "/api/my/products"
          : "/api/my/favorites";
    const data = await api<Page<Product>>(
      path + query({ keyword: q.value, page: n, size: 10 }),
    );
    if (seq !== run) return;
    items.value = data.content.filter(
      (x) => x.title && (!x.listingStatus || x.listingStatus === "LISTED"),
    );
    page.value = n;
    total.value = data.totalPages;
  } catch (e) {
    error.value = chatError(e);
  } finally {
    if (seq === run) busy.value = false;
  }
}
onMounted(() => load());
</script>
<template>
  <div class="im-line">
    <el-radio-group v-model="current" @change="load()"
      ><el-radio-button value="public">大厅</el-radio-button
      ><el-radio-button value="mine">我的发布</el-radio-button
      ><el-radio-button value="saved">收藏</el-radio-button></el-radio-group
    >
    <el-input
      v-if="current !== 'mine'"
      v-model="q"
      placeholder="关键词"
      @keyup.enter="load()"
    /><el-button @click="load()">查找</el-button>
  </div>
  <p v-if="error">{{ error }}</p>
  <p v-if="!busy && !items.length">本页没有可选的在售物品</p>
  <div class="im-scroll" style="max-height: 46vh">
    <div
      v-for="p in items"
      :key="p.productId || p.id"
      class="im-proof im-between"
    >
      <div>{{ p.title }} · {{ tradePrice(p.price, p.intentType) }}</div>
      <el-button @click="emit('select', p.productId || p.id)"
        >发送卡片</el-button
      >
    </div>
  </div>
  <div class="im-line">
    <el-button :disabled="page <= 0" @click="load(page - 1)">上一页</el-button
    >{{ page + 1
    }}<el-button :disabled="page + 1 >= total" @click="load(page + 1)"
      >下一页</el-button
    >
  </div>
</template>
