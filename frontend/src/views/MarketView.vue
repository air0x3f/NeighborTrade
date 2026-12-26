<script setup lang="ts">
import OperationsFeed from "../components/OperationsFeed.vue";
import IntentHelp from "../components/IntentHelp.vue";
import ContactLink from "../components/ContactLink.vue";

import PersonLink from "../components/PersonLink.vue";
import SearchBox from "../components/SearchBox.vue";
import FavoriteButton from "../components/FavoriteButton.vue";
import { auth } from "../core/auth";
import { counters, validPriceRange, type Counter } from "../core/engagement";
import { ElMessage } from "element-plus";
import { onMounted, ref, reactive } from "vue";
import { api, query } from "../core/api";
import { errorText, tradePrice, conditions } from "../core/display";
import type { Product, Page, Category } from "../core/models";
import { sellerTrust } from "../core/sellerTrust";
import SecureImage from "../components/SecureImage.vue";
import StateTag from "../components/StateTag.vue";
import { marketRegion, marketRegions } from "../core/regions";
import { useRoute, useRouter } from "vue-router";
import { marketSearch } from "../core/market";
const route = useRoute();
const router = useRouter();
const applied = marketSearch(route.query);
const area = ref([...applied.area]);
const products = ref<Product[]>([]),
  categories = ref<Category[]>([]),
  total = ref(0),
  page = ref(applied.page),
  loading = ref(false),
  error = ref("");
const box = ref<InstanceType<typeof SearchBox>>();
const counts = ref<Record<string, Counter>>({});
const expanded = ref(false);
const ranges = [
  ["0", "50"],
  ["50", "100"],
  ["100", "300"],
  ["300", "500"],
  ["500", "1000"],
  ["1000", ""],
];
const beginCounts = latestRequest();
async function refreshCounts() {
  const current = beginCounts();
  try {
    const next = await counters(products.value.map((item) => item.id));
    if (current()) counts.value = next;
  } catch {
    if (current()) ElMessage.warning("互动数据暂不可用，请重试");
  }
}
const filters = reactive({ ...applied.filters });
function flatten(items: Category[], prefix = ""): Category[] {
  return items.flatMap((c) => [
    { ...c, name: prefix + c.name },
    ...flatten(c.children || [], prefix + "　"),
  ]);
}
import { latestRequest } from "../core/latest";
const beginLoad = latestRequest();
async function load() {
  const current = beginLoad();
  loading.value = true;
  error.value = "";
  try {
    const result = await api<Page<Product>>(
      "/api/products" +
        query({
          ...applied.filters,
          ...marketRegion(applied.area),
          page: applied.page - 1,
          size: 12,
        }),
    );
    if (!current()) return;
    products.value = result.content;
    total.value = result.totalElements;
    if (products.value.length) void refreshCounts();
  } catch (e) {
    if (current()) error.value = errorText(e);
  } finally {
    if (current()) loading.value = false;
  }
}
function navigate(next: string) {
  // App.vue keys the page by fullPath, so navigating reloads the applied filters.
  if (route.fullPath === next) void load();
  else void router.push(next);
}
function search() {
  if (!validPriceRange(filters.minPrice, filters.maxPrice)) {
    ElMessage.warning("请输入有效价格，最低价不能高于最高价，最多保留两位小数");
    return;
  }
  const term = filters.keyword.trim();
  if (term && !/[\p{L}\p{N}]/u.test(term)) {
    ElMessage.warning("请输入有效关键词");
    return;
  }
  box.value?.remember(term);
  navigate(
    "/" +
      query({
        ...filters,
        keyword: filters.keyword.trim(),
        ...marketRegion(area.value),
      }),
  );
}
function changePage(next: number) {
  navigate(
    "/" +
      query({ ...applied.filters, ...marketRegion(applied.area), page: next }),
  );
}
onMounted(async () => {
  void load();
  try {
    categories.value = flatten(await api<Category[]>("/api/categories/tree"));
  } catch (e) {
    error.value = errorText(e);
  }
});
</script>
<template>
  <section class="market-hero">
    <div>
      <span class="eyebrow light">给闲置一个新开始</span>
      <h1>让闲置，找到<br />下一位主人<span>。</span></h1>
      <p>
        认真描述物品，清楚约定交接。<br />从一次预约开始，让好物继续被使用。
      </p>
      <RouterLink to="/publish" class="hero-button">发布一件闲置</RouterLink>
    </div>
    <div class="hero-art" aria-hidden="true">
      <div class="art-circle"></div>
      <div class="art-card card-back">
        <span>物品的新旅程</span>
        <div class="book-stack"><i></i><i></i><i></i></div>
      </div>
      <div class="art-card card-front">
        <div class="plant"><i></i><b></b><em></em><span></span></div>
        <small>好物 · 再次相遇</small>
        <div class="art-lines"><i></i><i></i></div>
      </div>
      <span class="art-spark">✳</span>
    </div>
  </section>
  <OperationsFeed />
  <div class="trust-strip">
    <span>✓ 审核通过后展示</span><span>✓ 交易约定有版本</span
    ><span>✓ 双方确认后完成</span>
  </div>
  <section class="section-heading">
    <div>
      <span class="eyebrow">发现好物</span>
      <h2>物品大厅</h2>
    </div>
    <p>正在寻找，也许刚好有人闲置。</p>
  </section>
  <IntentHelp
    @search="
      (v) => {
        Object.assign(filters, marketSearch({}).filters, v);
        area = [];
        expanded = true;
      }
    "
  />
  <form class="filter-panel market-filters" @submit.prevent="search">
    <SearchBox ref="box" v-model="filters.keyword" @choose="search" />
    <button
      class="fold"
      type="button"
      :aria-expanded="expanded"
      @click="expanded = !expanded"
    >
      {{ expanded ? "收起筛选" : "展开筛选" }}
    </button>
    <div class="advanced" :class="{ expanded }">
      <el-select
        v-model="filters.categoryId"
        placeholder="全部分类"
        clearable
        aria-label="商品分类"
        ><el-option
          v-for="c in categories"
          :key="c.id"
          :label="c.name"
          :value="c.id" /></el-select
      ><el-select v-model="filters.availability" aria-label="预约状态"
        ><el-option label="可预约" value="FREE" /><el-option
          label="已预约"
          value="RESERVED" /><el-option
          label="全部物品"
          value="ALL" /></el-select
      ><el-select v-model="filters.sort" aria-label="排序方式"
        ><el-option label="最新发布" value="newest" /><el-option
          label="价格从低到高"
          value="price_asc" /><el-option
          label="价格从高到低"
          value="price_desc" /></el-select
      ><el-select
        v-model="filters.deliveryMode"
        placeholder="全部交付方式"
        aria-label="交付方式"
      >
        <el-option value="" label="全部交付方式" /><el-option
          value="MEET"
          label="支持面交"
        /><el-option value="MAIL" label="支持邮寄" /><el-option
          value="ANY"
          label="两者皆可"
        /> </el-select
      ><el-select
        v-model="filters.negotiable"
        aria-label="议价方式"
        placeholder="全部价格方式"
        ><el-option label="全部价格方式" value="" /><el-option
          label="支持议价"
          value="true" /></el-select
      ><el-select
        v-model="filters.intentType"
        aria-label="交易意向"
        placeholder="全部意向"
        ><el-option label="全部意向" value="" /><el-option
          label="出售"
          value="SALE" /><el-option label="赠送" value="GIFT" /><el-option
          label="交换"
          value="EXCHANGE"
      /></el-select>
      <el-cascader
        v-model="area"
        :options="marketRegions"
        :props="{ checkStrictly: true }"
        filterable
        clearable
        placeholder="全国 · 选择省市"
        aria-label="物品所在省市"
      />
      <el-select
        v-model="filters.conditionCode"
        clearable
        placeholder="全部成色"
        aria-label="物品成色"
      >
        <el-option
          v-for="(label, code) in conditions"
          :key="code"
          :label="label"
          :value="code"
        />
      </el-select>
      <el-select
        v-model="filters.publishedDays"
        aria-label="发布时间"
        placeholder="不限时间"
      >
        <el-option
          v-for="(label, value) in {
            '': '不限时间',
            '1': '最近24小时',
            '3': '最近3天',
            '7': '最近7天',
            '30': '最近30天',
          }"
          :key="value"
          :label="label"
          :value="String(value)"
        />
      </el-select>
      <div class="amounts">
        <el-input
          v-model.trim="filters.minPrice"
          inputmode="decimal"
          placeholder="最低价"
          aria-label="最低价"
        />至<el-input
          v-model.trim="filters.maxPrice"
          inputmode="decimal"
          placeholder="最高价"
          aria-label="最高价"
        />
      </div>
      <div class="ranges">
        <small>价格（换物按参考价）</small>
        <button
          type="button"
          v-for="[low, high] in ranges"
          :key="low"
          :class="{
            picked: filters.minPrice === low && filters.maxPrice === high,
          }"
          @click="
            filters.minPrice = low;
            filters.maxPrice = high;
          "
        >
          {{ high ? low + "–" + high : low + " 以上" }}
        </button>
      </div>
      <el-button native-type="submit" :loading="loading" type="primary" plain
        >应用筛选</el-button
      >
    </div>
    <el-button
      text
      @click="
        Object.assign(filters, marketSearch({}).filters);
        area = [];
        navigate('/');
      "
      >清空筛选</el-button
    >
  </form>
  <el-alert
    v-if="error"
    :title="error"
    type="error"
    show-icon
    :closable="false"
    class="section-gap"
  />
  <el-button v-if="error" @click="load">重试</el-button>
  <el-button
    v-if="products.length && !Object.keys(counts).length"
    text
    @click="refreshCounts"
    >重新加载互动数据</el-button
  >
  <div v-loading="loading" class="catalog-area">
    <div v-if="products.length" class="product-grid">
      <article v-for="p in products" :key="p.id" class="catalog-item">
        <FavoriteButton
          v-if="counts[p.id] && auth.user?.id !== counts[p.id].sellerId"
          :id="p.id"
          :saved="counts[p.id].favorite"
          compact
          @change="
            (saved) => {
              counts[p.id].favorite = saved;
              counts[p.id].favorites += saved ? 1 : -1;
            }
          "
        />
        <RouterLink
          :to="{ path: '/products/' + p.id, query: route.query }"
          class="product-card"
          ><div class="card-image">
            <SecureImage lazy :src="p.coverImageUrl" :alt="p.title" /><StateTag
              :value="p.availability"
            />
          </div>
          <div class="product-card-body">
            <span class="category-label">{{ p.categoryName }}</span>
            <h3>{{ p.title }}</h3>
            <p>{{ p.descriptionSummary }}</p>
            <div class="product-meta">
              <span>{{ conditions[p.conditionCode] }}</span><span>{{
                p.locationText
              }}</span>
            </div>
            <small v-if="counts[p.id]" class="activity"
              >{{ counts[p.id].views }} 浏览 ·
              {{ counts[p.id].favorites }} 收藏</small
            >
            <small class="seller-trust">{{ sellerTrust(p, "card") }}</small>
            <div class="product-card-bottom">
              <strong
                >{{ tradePrice(p.price, p.intentType) }}
                <small v-if="p.negotiable" class="deal-tag"
                  >可议价</small
                ></strong
              ><span>查看详情</span>
            </div>
          </div></RouterLink
        >
        <ContactLink
          v-if="counts[p.id]"
          :peer="counts[p.id].sellerId"
          :product="p.id"
          label="我想要"
        />
        <PersonLink
          v-if="counts[p.id]"
          :id="counts[p.id].sellerId"
          :fallback="counts[p.id].displayName"
          class="nt-by"
        />
      </article>
    </div>
    <el-empty
      v-else-if="!loading && !error"
      description="暂时没有符合条件的物品，换个关键词看看"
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
    @current-change="changePage"
  />
</template>

<style scoped>
.catalog-item {
  position: relative;
  min-width: 0;
}
.catalog-item .product-card {
  display: block;
  flex: 1;
}
.activity {
  display: block;
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: #607367;
  margin: 10px 0 4px;
}
.advanced {
  display: contents;
}
.advanced > * {
  min-width: 0;
}
.amounts,
.ranges {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #576957;
}
.ranges {
  grid-column: 1/-1;
  flex-wrap: wrap;
}
.ranges button,
.fold {
  padding: 8px 10px;
  background: #f2f6f3;
  border: 0;
  border-radius: 8px;
  color: #35553c;
  cursor: pointer;
}
.ranges button.picked {
  background: #27583e;
  color: white;
}
.fold {
  display: none;
}
@media (max-width: 900px) {
  .market-filters {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 600px) {
  .fold {
    display: block;
  }
  .advanced:not(.expanded) {
    display: none;
  }
  .amounts {
    grid-column: 1/-1;
  }
  .market-filters {
    padding: 12px;
  }
  .catalog-item .product-card-body {
    padding: 10px;
  }
  .catalog-item .seller-trust {
    font-size: 12px;
  }
}

.seller-trust {
  display: block;
  margin: 0 0 12px;
  color: #365f49;
  font-size: 13px;
}
.market-filters > * {
  min-width: 0;
}
@media (min-width: 901px) {
  .market-filters {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
</style>
