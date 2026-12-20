<script setup lang="ts">
import { ref, watch, computed } from "vue";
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
const period = computed(() => {
  const today = Date.now(),
    rows = data.value?.trend ?? [];
  return Array.from({ length: days.value }, (_, index) => {
    const date = new Date(today - (days.value - 1 - index) * 86400000)
      .toISOString()
      .slice(0, 10);
    return {
      date,
      count: Number(
        rows.find((x) => String(x.day).startsWith(date))?.offers || 0,
      ),
    };
  });
});
const points = computed(() => {
  const peak = Math.max(1, ...period.value.map((x) => x.count));
  return period.value.map((x, i) => ({
    ...x,
    x: 20 + (320 * i) / (period.value.length - 1),
    y: 96 - (76 * x.count) / peak,
  }));
});
const states = computed(() => {
  const d = data.value;
  if (!d) return [];
  const values = [
    Number(d.accepted || 0),
    Number(d.rejected || 0),
    Number(d.withdrawn || 0),
    Number(d.expired || 0),
  ];
  const labels = ["已达成", "已拒绝", "已撤回", "已过期", "其他（含协商中）"];
  return [
    ...values,
    Math.max(0, Number(d.sessions) - values.reduce((a, b) => a + b, 0)),
  ].map((value, i) => ({ label: labels[i], value }));
});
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
          <div class="deal-caption">今日收到报价（UTC）</div>
          <strong>{{ period.at(-1)?.count }} 次</strong>
        </div>
        <div class="deal-band">
          <div class="deal-caption">履约率 · 完成 / 达成</div>
          <strong>{{
            data.accepted
              ? (((data.completed || 0) * 100) / data.accepted).toFixed(1) + "%"
              : "—"
          }}</strong>
        </div>
        <div class="deal-band">
          <div class="deal-caption">议价达成率 · 达成 / 会话</div>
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
          <svg
            v-if="data.trend.length"
            viewBox="0 0 360 122"
            role="img"
            aria-label="每日收到报价次数折线图"
            width="100%"
          >
            <path
              d="M20 96 H340 M20 58 H340 M20 20 H340"
              stroke="#d7e5df"
              stroke-dasharray="4 3"
            />
            <polyline
              fill="none"
              stroke="#137561"
              stroke-width="2.5"
              :points="points.map((p) => p.x + ',' + p.y).join(' ')"
            />
            <g v-for="p in points" :key="p.date">
              <circle :cx="p.x" :cy="p.y" r="3" fill="#137561">
                <title>{{ p.date }} · {{ p.count }} 次</title>
              </circle>
              <text
                v-if="p.count"
                text-anchor="middle"
                :x="p.x"
                :y="p.y - 7"
                font-size="10"
                fill="#155243"
              >
                {{ p.count }}
              </text>
            </g>
            <text x="5" y="115" font-size="11">
              {{ period[0]?.date.slice(5) }}
            </text>
            <text x="355" y="115" text-anchor="end" font-size="11">
              {{ period.at(-1)?.date.slice(5) }}
            </text>
          </svg>
          <p v-if="!data.trend.length">暂无报价</p>
          <div v-for="x in data.trend" :key="x.day" class="deal-bar">
            {{ x.day
            }}<span>{{ x.offers }} 次 · 平均 {{ yuan(x.average) }}</span>
          </div>
        </div>
        <div>
          <template v-if="data.sessions"
            ><h3>议价状态分布</h3>
            <div v-for="s in states" :key="s.label" class="deal-caption">
              <div class="deal-bar">
                {{ s.label }}<span>{{ s.value }} 次</span>
              </div>
              <el-progress
                :percentage="Math.round((100 * s.value) / data.sessions)"
                :show-text="false"
                color="#137561"
              /></div
          ></template>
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
