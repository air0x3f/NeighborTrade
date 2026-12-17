<script setup lang="ts">
import { computed, ref, onMounted } from "vue";
import { api, query } from "../core/api";
import { errorText } from "../core/display";
interface Rank {
  productId: string;
  title: string;
  count: number;
}
interface Dashboard {
  listed: number;
  views: number;
  favorites: number;
  sales: {
    ordinary: number;
    waitlist: number;
    bundles: number;
    exchanges: number;
    completed: number;
    reservations: number;
  };
  trend: { date: string; views: number; additions: number }[];
  mostViewed: Rank | null;
  mostSaved: Rank | null;
}
const props = defineProps<{ productId?: string; compact?: boolean }>();
const info = ref<Dashboard>(),
  error = ref(""),
  busy = ref(false);
async function load() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    info.value = await api<Dashboard>(
      "/api/my/analytics" + query({ productId: props.productId }),
    );
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
const peak = computed(() =>
  Math.max(
    1,
    ...(info.value?.trend.flatMap((d) => [d.views, d.additions]) ?? []),
  ),
);
onMounted(load);
</script>
<template>
  <section v-loading="busy" class="metrics">
    <div class="metric-header">
      <h2>{{ productId ? "单件商品" : "全部商品" }}</h2>
      <RouterLink v-if="compact" to="/analytics">查看七日趋势 →</RouterLink>
      <el-button v-else :disabled="busy" @click="load">刷新数据</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false"
      ><el-button @click="load">重试</el-button></el-alert
    >
    <template v-else-if="info">
      <div class="numbers">
        <div
          v-for="(v, k) in {
            在售商品: info.listed,
            有效浏览: info.views,
            当前收藏: info.favorites,
            累计预约: info.sales.reservations,
            已完成交易: info.sales.completed,
          }"
          :key="k"
        >
          {{ k }}<strong>{{ v }}</strong>
        </div>
      </div>
      <template v-if="!compact">
        <p>
          普通预约 {{ info.sales.ordinary }} · 候补转预约
          {{ info.sales.waitlist }} · 组合预约 {{ info.sales.bundles }} · 换物
          {{ info.sales.exchanges }}
        </p>
        <p class="note">
          组合按组计一次，候补转正才计入预约。换物单列，已完成交易含换物。浏览按次数统计，收藏按当前用户与商品的配对数统计。
        </p>
        <h3>最近 7 天 <small>UTC</small></h3>
        <div v-if="info.trend.some((d) => d.views || d.additions)">
          <span class="legend">有效浏览</span>
          <span class="legend gold">新增收藏</span>
          <div class="bars">
            <div v-for="d in info.trend" :key="d.date">
              <div
                :title="
                  d.date + ' 浏览 ' + d.views + ' 新增收藏 ' + d.additions
                "
                class="pair"
              >
                <div
                  v-for="(n, i) in [d.views, d.additions]"
                  :key="i"
                  :class="{ gold: i }"
                  :style="{ height: (n / peak) * 125 + 'px' }"
                >
                  <span>{{ n }}</span>
                </div>
              </div>
              <small>{{ d.date.slice(5) }}</small>
            </div>
          </div>
        </div>
        <el-empty
          v-else
          :image-size="65"
          description="近七天暂无浏览和新增收藏"
        />
        <div
          class="ranking"
          v-for="(row, k) in {
            浏览最多: info.mostViewed,
            收藏最多: info.mostSaved,
          }"
          :key="k"
        >
          <b>{{ k }}</b><RouterLink v-if="row" :to="'/manage/' + row.productId"
            >{{ row.title }} · {{ row.count }}</RouterLink
          ><span v-else>暂无记录</span>
        </div>
      </template>
    </template>
  </section>
</template>
<style scoped>
.metrics {
  background: white;
  border-radius: 16px;
  padding: clamp(14px, 3vw, 30px);
  margin-bottom: 24px;
  min-height: 100px;
}
.metric-header,
.ranking {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
h2 {
  margin: 0;
  font-size: 19px;
}
a {
  color: var(--el-color-primary);
  overflow-wrap: anywhere;
}
.numbers,
.bars {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 8px;
  margin: 20px 0 0;
}
.numbers > div {
  background: #f2f7f4;
  padding: 12px;
  border-radius: 10px;
  font-size: 14px;
}
strong {
  display: block;
  font-size: clamp(20px, 2.4vw, 30px);
  overflow-wrap: anywhere;
}
.bars {
  grid-template-columns: repeat(7, minmax(0, 1fr));
  text-align: center;
  gap: 2px;
  margin: 10px 0 24px;
  overflow: auto;
}
.pair {
  height: 160px;
  display: flex;
  gap: 3px;
  align-items: flex-end;
  justify-content: center;
  border-bottom: 1px solid #dce5df;
}
.pair div,
.legend:before {
  background: #247452;
  border-radius: 4px 4px 0 0;
  width: 34%;
  max-width: 32px;
  position: relative;
}
.pair .gold,
.gold:before {
  background: #efae46;
}
.pair span {
  position: absolute;
  bottom: 100%;
  left: 50%;
  transform: translateX(-50%);
  font-size: 12px;
}
.legend:before {
  content: "";
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-right: 6px;
}
.note,
.legend,
small {
  font-size: 14px;
  color: #52695e;
  margin-right: 6px;
}
.ranking {
  padding: 12px 0;
  border-top: 1px solid #e3ebe6;
}
@media (max-width: 700px) {
  .numbers {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .numbers > div {
    padding: 8px;
    font-size: 12px;
  }
  .bars small {
    margin: 0;
    font-size: 11px;
  }
  .pair {
    gap: 1px;
  }
}
</style>
