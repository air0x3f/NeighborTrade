<script setup lang="ts">
import TradeProof from "../components/TradeProof.vue";
import { useRoute } from "vue-router";
const id = String(useRoute().params.id);
</script>
<template>
  <div class="deal-page"><TradeProof :id="id" full /></div>
</template>
