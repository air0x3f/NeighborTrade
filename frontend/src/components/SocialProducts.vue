<script setup lang="ts">
import ContactLink from "../components/ContactLink.vue";

import { ref, onMounted, nextTick } from "vue";
import { useRoute, useRouter } from "vue-router";
import { auth } from "../core/auth";
import { api, query } from "../core/api";
import { restoredPage, intents, type Member } from "../core/community";
import type { Page, Product, Category } from "../core/models";
import { counters, type Counter } from "../core/engagement";
import { tradePrice, conditions, date, errorText } from "../core/display";
import { sellerTrust } from "../core/sellerTrust";
import PersonLink from "./PersonLink.vue";
import FavoriteButton from "./FavoriteButton.vue";
import SecureImage from "./SecureImage.vue";
import StateTag from "./StateTag.vue";
const props = defineProps<{ owner?: string }>(),
  route = useRoute(),
  router = useRouter();
const get = (k: string, f = "") =>
  typeof route.query[k] === "string" ? String(route.query[k]) : f;
const filters = ref({
  keyword: get("keyword"),
  sort: get("sort", "newest"),
  categoryId: get("categoryId"),
  availability: get("availability", "ALL"),
  conditionCode: get("conditionCode"),
  intent: get("intent", "ALL"),
  seller: get("seller"),
});
const categories = ref<Category[]>([]),
  sellers = ref<Member[]>([]),
  error = ref(""),
  busy = ref(false),
  page = ref(restoredPage(route.query.page)),
  total = ref(0);
type Card = Pick<
  Product,
  | "title"
  | "price"
  | "coverImageUrl"
  | "conditionCode"
  | "locationText"
  | "intentType"
> &
  Partial<Product> & {
    productId?: string;
    sellerId?: string;
    publishedAt?: string;
  };
const items = ref<(Card & { id: string })[]>([]),
  counts = ref<Record<string, Counter>>({});
function flat(cs: Category[]): Category[] {
  return cs.flatMap((c) => [c, ...flat(c.children || [])]);
}
async function search(q: string) {
  if (!auth.user) return;
  try {
    sellers.value = (
      await api<Page<Member>>(
        "/api/people/" + auth.user.id + "/members" + query({ q, size: 50 }),
      )
    ).content;
  } catch (e) {
    error.value = errorText(e);
  }
}
async function load() {
  busy.value = true;
  error.value = "";
  const { intent, seller, ...rest } = filters.value;
  try {
    if (props.owner)
      categories.value = flat(await api<Category[]>("/api/categories/tree"));
    else await search("");
    const data = await api<Page<Card>>(
      (props.owner
        ? "/api/people/" + props.owner + "/products"
        : "/api/my/community/feed") +
        query({
          page: page.value - 1,
          size: 12,
          ...(props.owner
            ? { ...rest, intentType: intent === "ALL" ? "" : intent }
            : { intent, seller }),
        }),
    );
    items.value = data.content.map((c) => ({ ...c, id: c.id || c.productId! }));
    total.value = data.totalElements;
    counts.value = await counters(items.value.map((c) => c.id));
    await nextTick();
    const y = Number(sessionStorage.getItem("nt-back:" + route.fullPath));
    sessionStorage.removeItem("nt-back:" + route.fullPath);
    if (y > 0) window.scrollTo(0, y);
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
function remember() {
  sessionStorage.setItem("nt-back:" + route.fullPath, String(window.scrollY));
}
function apply(n = 1) {
  const url = {
    path: route.path,
    query: { ...filters.value, page: String(n) },
  };
  if (router.resolve(url).fullPath === route.fullPath) void load();
  else void router.replace(url);
}
onMounted(load);
</script>
<template>
  <div class="nt-stack">
    <form @submit.prevent="apply()" class="nt-grid">
      <el-select v-model="filters.intent" aria-label="交易意向"
        ><el-option
          v-for="(label, key) in intents"
          :value="key"
          :label="label"
          :key="key"
      /></el-select>
      <template v-if="owner">
        <el-input
          v-model="filters.keyword"
          clearable
          placeholder="搜索这位卖家的闲置"
          maxlength="100"
        />
        <el-select v-model="filters.categoryId" clearable placeholder="全部分类"
          ><el-option
            v-for="c in categories"
            :value="c.id"
            :key="c.id"
            :label="c.name"
        /></el-select>
        <el-select v-model="filters.sort" aria-label="排序"
          ><el-option label="最新发布" value="newest" /><el-option
            label="价格升序"
            value="price_asc" /><el-option label="价格降序" value="price_desc"
        /></el-select>
        <el-select
          v-model="filters.conditionCode"
          clearable
          placeholder="全部成色"
          ><el-option
            v-for="(l, k) in conditions"
            :key="k"
            :value="k"
            :label="l"
        /></el-select>
        <el-select v-model="filters.availability" aria-label="可预约状态"
          ><el-option label="全部状态" value="ALL" /><el-option
            label="可预约"
            value="FREE" /><el-option label="已被预约" value="RESERVED"
        /></el-select>
      </template>
      <el-select
        v-else
        v-model="filters.seller"
        remote
        filterable
        clearable
        :remote-method="search"
        placeholder="搜索关注的卖家"
        ><el-option
          v-for="s in sellers"
          :value="s.user.userId"
          :key="s.user.userId"
          :label="s.user.displayName"
      /></el-select>
      <el-button type="primary" :loading="busy" native-type="submit">{{
        owner ? "筛选" : "刷新动态"
      }}</el-button>
    </form>
    <div v-if="error">
      {{ error }} <el-button @click="load">重试</el-button>
    </div>
    <el-skeleton v-else-if="busy" animated /><el-empty
      v-else-if="!items.length"
      :description="
        owner ? '暂无符合条件的闲置' : '暂无动态，去商品大厅关注卖家'
      "
    />
    <div class="product-grid" v-else>
      <article class="catalog-item" v-for="p in items" :key="p.id">
        <FavoriteButton
          v-if="counts[p.id] && auth.user?.id !== counts[p.id].sellerId"
          :id="p.id"
          :saved="counts[p.id].favorite"
          compact
          @change="
            (v) => {
              counts[p.id].favorite = v;
              counts[p.id].favorites += v ? 1 : -1;
            }
          "
        />
        <RouterLink
          class="product-card"
          :to="{
            path: '/products/' + p.id,
            query: owner ? { store: route.fullPath } : {},
          }"
          @click="remember"
        >
          <div class="card-image">
            <SecureImage :src="p.coverImageUrl" :alt="p.title" /><StateTag
              v-if="p.availability"
              :value="p.availability"
            />
          </div>
          <div class="product-card-body">
            <h3>{{ p.title }}</h3>
            <p>
              {{ intents[p.intentType || "SALE"] }} ·
              {{ conditions[p.conditionCode] }} · {{ p.locationText }}
            </p>
            <small v-if="p.publishedAt">{{ date(p.publishedAt) }}</small>
            <small v-if="counts[p.id]"
              >{{ counts[p.id].views }} 浏览 ·
              {{ counts[p.id].favorites }} 收藏</small
            >
            <small v-if="owner">{{ sellerTrust(p as Product, "card") }}</small>
            <div class="product-card-bottom">
              <strong>{{ tradePrice(p.price, p.intentType) }}</strong><span
                >查看详情</span
              >
            </div>
          </div> </RouterLink
        ><ContactLink :product="p.id" :peer="p.sellerId" /><PersonLink
          v-if="p.sellerId"
          class="nt-by"
          :id="p.sellerId"
        />
      </article>
    </div>
    <el-pagination
      v-if="total > 12"
      :total="total"
      :current-page="page"
      :page-size="12"
      layout="prev,pager,next"
      :pager-count="5"
      @current-change="apply"
    />
  </div>
</template>
