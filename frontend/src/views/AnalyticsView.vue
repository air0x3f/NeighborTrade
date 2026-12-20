<script setup lang="ts">
import NegotiationAnalytics from "../components/NegotiationAnalytics.vue";
import SellerOverview from "../components/SellerOverview.vue";
import { useRoute } from "vue-router";
const id = String(useRoute().query.productId ?? "");
</script>
<template>
  <div class="page-heading">
    <h1>商品数据分析</h1>
    <RouterLink to="/my/products">返回我的发布</RouterLink>
  </div>
  <p v-if="id">
    <RouterLink to="/analytics">全部商品</RouterLink> / 商品编号 {{ id }}
  </p>
  <SellerOverview :product-id="id || undefined" />
  <NegotiationAnalytics :product="id" />
</template>
