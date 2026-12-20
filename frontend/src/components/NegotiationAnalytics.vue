<script setup lang="ts">
import { ref, watch } from "vue";
import { api, query } from "../core/api";
import { errorText } from "../core/display";
import { yuan } from "../core/trading";
const props = defineProps<{ product: string }>();
type Metrics = Record<string, number> & {
  trend: { day: string; average: number; offers: number }[];
  ranking: { productId: string; title: string; sessions: number }[];
};
const days = ref(7),
  data = ref<Metrics>(),
  error = ref("");
const labels = {
  sessions: "协商数",
  rounds: "总轮次",
  received: "收到报价",
  pending: "当前待处理",
  active: "当前有效",
  accepted: "已达成",
  completed: "实际完成",
  cancelled: "已取消或终止",
  rejected: "拒绝",
  withdrawn: "撤回",
  expired: "过期",
  avgRounds: "平均轮数",
  responseSeconds: "平均首次响应（秒）",
  percentOfList: "实成交与标价比（%）",
};
const money = {
  listAmount: "原价完成金额",
  completedAmount: "议价完成金额",
  meanSaving: "平均优惠",
  bundleSaving: "组合优惠合计",
};
let seq = 0;
watch(
  days,
  async (v) => {
    const s = ++seq;
    error.value = "";
    try {
      const result = await api<Metrics>(
        "/api/negotiations/analytics" +
          query({ product: props.product, days: v }),
      );
      if (s === seq) data.value = result;
    } catch (e) {
      if (s === seq) error.value = errorText(e);
    }
  },
  { immediate: true },
);
</script>
<template>
  <section class="deal-box">
    <div class="deal-bar">
      <h2>议价与实际成交</h2>
      <el-radio-group v-model="days"
        ><el-radio-button :value="7">近 7 天</el-radio-button
        ><el-radio-button :value="30">近 30 天</el-radio-button></el-radio-group
      >
    </div>
    <p class="deal-caption">
      按协商发起日统计，待办显示当前值。成交金额只计已完成交易，商品维度按分摊额，日期按
      UTC 计算。
    </p>
    <p v-if="error" class="deal-error">{{ error }}</p>
    <template v-else-if="data">
      <div class="deal-fields">
        <div v-for="(label, key) in labels" :key="key">
          <div class="deal-caption">{{ label }}</div>
          <strong>{{
            data[key] ??
            (key.startsWith("avg") ||
            key === "responseSeconds" ||
            key === "percentOfList"
              ? "—"
              : 0)
          }}</strong>
        </div>
        <div class="deal-band">
          <div class="deal-caption">议价达成率</div>
          <strong>{{
            data.sessions
              ? (((data.accepted || 0) * 100) / data.sessions).toFixed(1) + "%"
              : "—"
          }}</strong>
        </div>
        <div class="deal-band" v-for="(label, key) in money" :key="key">
          <div class="deal-caption">{{ label }}</div>
          <strong>{{ yuan(data[key]) }}</strong>
        </div>
      </div>
      <div class="deal-grid">
        <div>
          <h3>每日收到的报价</h3>
          <p v-if="!data.trend.length">暂无报价</p>
          <div v-for="x in data.trend" :key="x.day" class="deal-bar">
            {{ x.day
            }}<span>{{ x.offers }} 次 · 平均 {{ yuan(x.average) }}</span>
          </div>
        </div>
        <div>
          <h3>商品议价排行</h3>
          <p v-if="!data.ranking.length">暂无记录</p>
          <RouterLink
            v-for="x in data.ranking"
            :key="x.productId"
            class="deal-bar"
            :to="'/negotiations?product=' + x.productId"
            >{{ x.title }}<span>{{ x.sessions }} 次 ›</span></RouterLink
          >
        </div>
      </div>
    </template>
  </section>
</template>
