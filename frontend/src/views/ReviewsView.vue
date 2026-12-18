<script setup lang="ts">
import ReviewCenter from "../components/ReviewCenter.vue";
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">交易记录</span>
    <h1>我的评价</h1>
    <p>
      双方评价后同时解锁。单方评价在截止时解锁，未评价不会自动计分。解锁后 30
      天内可追加一次。
    </p>
  </div>
  <ReviewCenter />
</template>
