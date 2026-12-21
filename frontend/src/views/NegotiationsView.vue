<script setup lang="ts">
import { ref, reactive, onMounted, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, query } from "../core/api";
import { auth } from "../core/auth";
import { errorText } from "../core/display";
import {
  type Deal,
  terms,
  stamp,
  remaining,
  yuan,
  cents,
  format,
  useTrading,
  picture,
} from "../core/trading";
import type { Page } from "../core/models";
import DealActions from "../components/DealActions.vue";
import SecureImage from "../components/SecureImage.vue";
import PersonLink from "../components/PersonLink.vue";
const route = useRoute(),
  router = useRouter(),
  me = auth.user!.id,
  id = route.params.id;
const tabs = {
  all: "全部",
  todo: "等我处理",
  waiting: "等对方",
  mine: "我的出价",
  received: "收到的报价",
  soon: "即将过期",
  accepted: "已达成",
  history: "历史",
};
const filter = reactive({
  tab: "all",
  q: "",
  state: "",
  sort: "latest",
  min: "",
  max: "",
  from: "",
  to: "",
  product: "",
  ...route.query,
});
const page = ref(Number(route.query.page || 1)),
  total = ref(0),
  pending = ref(0),
  rows = ref<Deal[]>([]),
  busy = ref(false),
  error = ref("");
import { deliveryLabel, type History } from "../core/delivery";
import { onBeforeUnmount } from "vue";
interface Price {
  revision: number;
  price: number;
  published: string;
}
const prices = ref<Price[]>([]),
  cursor = ref<string>(),
  loading = ref(false),
  priceError = ref(""),
  priceTotal = ref(0);
let left = false;
onBeforeUnmount(() => {
  left = true;
});
async function morePrices() {
  if (loading.value || !filter.product) return;
  loading.value = true;
  priceError.value = "";
  try {
    const result = await api<History<Price>>(
      "/api/negotiations/prices/" +
        filter.product +
        "/page?size=50" +
        (cursor.value ? "&before=" + cursor.value : ""),
    );
    if (left || auth.user?.id !== me) return;
    prices.value.push(...result.content);
    cursor.value = result.nextCursor;
    priceTotal.value = result.total;
  } catch (e) {
    priceError.value = errorText(e);
  } finally {
    loading.value = false;
  }
}
onMounted(morePrices);
const now = useTrading(() => load(true));
let serial = 0;
const grouped = computed(() => filter.tab === "received" && !id);
async function load(silent = false) {
  const request = ++serial;
  if (!silent) busy.value = true;
  try {
    const url = "/api/negotiations";
    const data = id
      ? await api<Deal>(url + "/" + id)
      : await api<Page<Deal>>(url + query({ ...filter, page: page.value - 1 }));
    if (request !== serial) return;
    rows.value = "content" in data ? data.content : [data];
    if (grouped.value)
      rows.value.sort((a, b) => a.productId.localeCompare(b.productId));
    total.value = "content" in data ? data.totalElements : 1;
    error.value = "";
    pending.value = await api<number>(url + "/pending");
  } catch (e) {
    if (request === serial) error.value = errorText(e);
  } finally {
    if (request === serial) busy.value = false;
  }
}
function filterNow(p = 1) {
  page.value = p;
  void router.replace("/negotiations" + query({ ...filter, page: p }));
  void load();
}
onMounted(() => load());
</script>
<template>
  <div class="deal-page">
    <p v-if="priceError" role="alert">
      {{ priceError }}<el-button @click="morePrices">重试价格记录</el-button>
    </p>
    <details v-if="prices.length" class="deal-box">
      <summary>公开价格历史</summary>
      <p v-for="p in prices" :key="p.revision">
        {{ stamp(p.published) }} · {{ yuan(p.price) }}
      </p>
      <small>已读 {{ prices.length }} 条 · 当前共 {{ priceTotal }} 条</small
      ><el-button v-if="cursor" :loading="loading" @click="morePrices"
        >加载更早价格</el-button
      >
    </details>
    <div class="deal-bar">
      <h1>{{ id ? "协商详情" : "议价中心" }}</h1>
      <RouterLink v-if="id" to="/negotiations">全部议价</RouterLink
      ><span class="deal-tag">等我处理 {{ pending }}</span>
    </div>
    <section v-if="!id" class="deal-box">
      <div class="deal-actions">
        <el-button
          v-for="(label, k) in tabs"
          :key="k"
          :type="filter.tab === k ? 'primary' : 'default'"
          @click="
            filter.tab = k;
            filterNow();
          "
          >{{ label }}</el-button
        >
      </div>
      <form @submit.prevent="filterNow()">
        <div class="deal-fields">
          <el-input
            aria-label="商品名称"
            v-model="filter.q"
            clearable
            placeholder="商品名称"
          />
          <el-select aria-label="排序" v-model="filter.sort"
            ><el-option label="最近更新" value="latest" /><el-option
              label="最先到期"
              value="due" /><el-option label="报价从高到低" value="amount"
          /></el-select>
          <el-select
            placeholder="全部状态"
            aria-label="状态"
            clearable
            v-model="filter.state"
            ><el-option
              v-for="s in [
                'ACTIVE',
                'ACCEPTED',
                'REJECTED',
                'WITHDRAWN',
                'EXPIRED',
                'INVALIDATED',
                'CLOSED',
              ]"
              :key="s"
              :value="s"
              :label="terms[s]"
          /></el-select>
          <el-button native-type="submit" type="primary">筛选</el-button>
        </div>
        <details>
          <summary>金额与提交时间</summary>
          <div class="deal-fields">
            <label>最低报价<el-input v-model="filter.min" /></label
            ><label>最高报价<el-input v-model="filter.max" /></label>
            <label>开始日期<el-input type="date" v-model="filter.from" /></label
            ><label>结束日期<el-input type="date" v-model="filter.to" /></label>
          </div>
        </details>
      </form>
      <p v-if="grouped" class="deal-caption">
        本页按首件商品分组。点击商品名称可查看包含此商品的全部报价。
      </p>
    </section>
    <p role="alert" class="deal-error" v-if="error">
      {{ error }} <el-button @click="load()">重试</el-button>
    </p>
    <el-skeleton v-if="busy && !rows.length" animated /><el-empty
      v-else-if="!rows.length && !error"
      description="没有符合条件的议价记录"
    />
    <article
      v-for="d in rows"
      :key="d.id"
      class="deal-card"
      :class="{ quiet: !d.actionable }"
    >
      <div class="deal-bar">
        <div class="deal-actions">
          <SecureImage
            v-if="d.coverId"
            class="deal-photo"
            :src="picture(d.productId, d.coverId)!"
          />
          <div>
            <RouterLink
              :to="
                grouped
                  ? '/negotiations?tab=received&product=' + d.productId
                  : '/negotiations/' + d.id
              "
              ><strong>{{ d.title }}</strong></RouterLink
            >
            <div class="deal-caption">
              <PersonLink
                :id="d.buyer === me ? d.seller : d.buyer"
                :fallback="d.buyer === me ? d.sellerName : d.buyerName"
              />
              · {{ stamp(d.changed) }}
            </div>
          </div>
        </div>
        <span class="deal-tag"
          >{{
            d.state === "ACTIVE"
              ? d.actionable
                ? d.recipient === me
                  ? "等我处理"
                  : "等对方处理"
                : "已失效"
              : terms[d.state]
          }}
          {{ d.tradeState ? terms[d.tradeState] : "" }}</span
        >
      </div>
      <div class="deal-band">
        <div class="deal-bar">
          <b class="deal-amount">{{ yuan(d.latest) }}</b><span
            v-if="d.actionable"
            >剩余 {{ remaining(d.expires, now) }}</span
          >
        </div>
        <div class="deal-caption">
          第 {{ d.turn }} 轮 · 原价 {{ yuan(d.original) }} · 优惠 ¥{{
            format(cents(d.original)! - cents(d.latest)!)
          }}
        </div>
        <div v-for="p in d.items" :key="p.product_id" class="deal-caption">
          {{ p.title }} {{ yuan(p.price) }} ·
          {{ deliveryLabel(p.delivery_mode) }}
          {{ p.final_price != null ? " → " + yuan(p.final_price) : "" }}
        </div>
      </div>
      <DealActions :d="d" :now="now" :short="!id" @done="load(true)" />
      <section v-if="id">
        <h3>协商进度</h3>
        <p v-if="d.reason">{{ d.reason }}</p>
        <div class="deal-guide">
          <div class="deal-step" v-for="r in d.rounds" :key="r.turn">
            <b
              >第 {{ r.turn }} 轮 ·
              {{ r.author === d.buyer ? "买家出价" : "卖家还价" }}
              {{ yuan(r.amount) }}</b
            >　{{ terms[r.state] }}
            <p class="deal-caption">
              {{ stamp(r.sent) }} 至 {{ stamp(r.expires) }} · 优惠 ¥{{
                format(cents(d.original)! - cents(r.amount)!)
              }}
            </p>
            <p v-if="r.note">{{ r.note }}</p>
          </div>
        </div>
        <RouterLink
          v-if="d.trade_id"
          class="deal-link"
          :to="'/confirmation/' + d.trade_id"
          >查看交易确认单与时间轴</RouterLink
        >
      </section>
    </article>
    <el-pagination
      v-if="total > 20 && !id"
      :current-page="page"
      :page-size="20"
      layout="prev,pager,next"
      :total="total"
      @current-change="filterNow"
    />
  </div>
</template>
