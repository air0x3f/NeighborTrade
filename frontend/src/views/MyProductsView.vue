<script setup lang="ts">
import { ref, onMounted } from "vue";
import { api } from "../core/api";
import { errorText, tradePrice } from "../core/display";
import type { Page, Product } from "../core/models";
import SecureImage from "../components/SecureImage.vue";
import StateTag from "../components/StateTag.vue";
const rows = ref<Product[]>([]),
  page = ref(1),
  total = ref(0),
  busy = ref(false),
  error = ref("");
async function load() {
  busy.value = true;
  try {
    const data = await api<Page<Product>>(
      "/api/my/products?page=" + (page.value - 1) + "&size=12",
    );
    rows.value = data.content;
    total.value = data.totalElements;
    error.value = "";
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
onMounted(load);
</script>
<template>
  <div class="page-heading">
    <div>
      <span class="eyebrow">我的物品</span>
      <h1>每件闲置，都有下一站。</h1>
      <p>管理商品资料、图片、审核和上下架。</p>
    </div>
    <RouterLink to="/publish" class="button-link">发布闲置</RouterLink>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div v-loading="busy" class="catalog-area">
    <div class="product-grid">
      <RouterLink
        v-for="p in rows"
        :key="p.id"
        :to="'/manage/' + p.id"
        class="product-card"
        ><div class="card-image">
          <SecureImage
            :src="p.coverPreviewUrl"
            :alt="p.title"
            private
          /><StateTag :value="p.listingStatus" />
        </div>
        <div class="product-card-body">
          <span class="category-label">{{ p.categoryName }}</span>
          <h3>{{ p.title }}</h3>
          <div class="tag-row">
            <StateTag :value="p.auditStatus" /><StateTag
              v-if="p.listingStatus === 'LISTED'"
              :value="p.availability"
            />
          </div>
          <div class="product-card-bottom">
            <strong>{{ tradePrice(p.price, p.intentType) }}</strong
            ><span>管理物品</span>
          </div>
        </div></RouterLink
      >
    </div>
    <el-empty
      v-if="!busy && !rows.length && !error"
      description="还没有发布物品，从一件闲置开始吧"
    />
  </div>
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
