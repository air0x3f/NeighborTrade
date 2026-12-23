<script setup lang="ts">
import ReportEntry from "../components/ReportEntry.vue";
import { deliveryLabel } from "../core/delivery";
import OfferDialog from "../components/OfferDialog.vue";
import type { Part } from "../core/trading";
import ContactLink from "../components/ContactLink.vue";

import FollowButton from "../components/FollowButton.vue";
import PersonLink from "../components/PersonLink.vue";
import { ref, onMounted, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, query } from "../core/api";
import { bundleSummary } from "../core/bundle";
import { auth, hasRole } from "../core/auth";
import {
  money,
  tradePrice,
  conditions,
  errorText,
  intentLabel,
} from "../core/display";
import type { Product, Page, ReservationDetail } from "../core/models";
import { sellerTrust } from "../core/sellerTrust";
import ProductShare from "../components/ProductShare.vue";
import FavoriteButton from "../components/FavoriteButton.vue";
import {
  counters,
  recordVisit,
  setAlert,
  type Counter,
} from "../core/engagement";
import SecureImage from "../components/SecureImage.vue";
import StateTag from "../components/StateTag.vue";
const route = useRoute(),
  router = useRouter(),
  p = ref<Product | null>(null),
  otherProducts = ref<Product[]>([]),
  error = ref(""),
  busy = ref(false),
  photo = ref(0),
  message = ref("");
type Suggestion = Pick<
  Product,
  "title" | "price" | "intentType" | "coverImageUrl"
> & { productId: string; score: number };
const stats = ref<Counter>(),
  similar = ref<Suggestion[]>([]),
  recommendCounts = ref<Record<string, Counter>>({});
const alertBusy = ref(false),
  countFailed = ref(false);
async function visit(product: Product) {
  countFailed.value = false;
  try {
    stats.value = await recordVisit(product.id, !!auth.user);
  } catch {
    try {
      stats.value = (await counters([product.id]))[product.id];
    } catch {
      countFailed.value = true;
    }
  }
}
async function recommendations(id: string) {
  try {
    similar.value = await api<Suggestion[]>("/api/products/" + id + "/similar");
    recommendCounts.value = await counters(
      similar.value.map((item) => item.productId),
    );
  } catch {
    similar.value = [];
  }
}
async function toggleAlert() {
  if (!stats.value || alertBusy.value) return;
  alertBusy.value = true;
  try {
    await setAlert(stats.value.productId, !stats.value.alert);
    stats.value.alert = !stats.value.alert;
    ElMessage.success("已更新降价提醒");
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    alertBusy.value = false;
  }
}
const mine = computed(() => auth.user?.id === p.value?.seller?.id);
type BundleOption = {
  id: string;
  title: string;
  price: number;
  intentType: string;
  tradeVersion: number;
  negotiable?: boolean;
  bundleOffer?: boolean;
};
const bundleOpen = ref(false);
const options = ref<BundleOption[]>([]);
const selected = ref<string[]>([]);
const bundle = computed(() =>
  bundleSummary(p.value, options.value, selected.value),
);
const pricePart = computed<Part | undefined>(() =>
  p.value?.pricing
    ? {
        id: p.value.id,
        title: p.value.title,
        price: p.value.price,
        ...p.value.pricing,
        coverImageUrl: p.value.images?.[0]?.imageUrl,
      }
    : undefined,
);
const groupParts = computed<Part[]>(() =>
  pricePart.value
    ? [
        pricePart.value,
        ...options.value.filter((o) => selected.value.includes(o.id)),
      ]
    : [],
);
let bundleRequest: { signature: string; key: string } | undefined;

async function joinWaitlist() {
  if (busy.value || !p.value) return;
  busy.value = true;
  try {
    await api("/api/products/" + p.value.id + "/waitlist", "POST");
    ElMessage.success("已加入候补，请查看最新状态");
    await router.push("/trade-coordination");
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}

async function openBundle() {
  if (busy.value || !p.value) return;
  busy.value = true;
  try {
    options.value = await api<BundleOption[]>(
      "/api/products/" + p.value.id + "/bundle-options",
    );
    selected.value = [];
    bundleOpen.value = true;
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}

async function reserveBundle() {
  if (busy.value || !bundle.value) return;
  busy.value = true;
  const productIds = bundle.value.ids;
  const signature = JSON.stringify([productIds, message.value]);
  if (bundleRequest?.signature !== signature)
    bundleRequest = { signature, key: crypto.randomUUID() };
  try {
    const result = await api<ReservationDetail>(
      "/api/reservation-bundles",
      "POST",
      {
        productIds,
        message: message.value || null,
        key: bundleRequest.key,
      },
    );
    ElMessage.success("组合预约已提交，等待卖家处理");
    await router.push("/trades/" + result.summary.id);
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
async function loadOtherProducts(sellerId: string, excludeProductId: string) {
  try {
    const page = await api<Page<Product>>(
      "/api/products" + query({ sellerId, excludeProductId, size: 6 }),
    );
    otherProducts.value = page.content;
  } catch {
    // A secondary request must never block the product or its actions.
    otherProducts.value = [];
  }
}
async function load() {
  try {
    p.value = await api<Product>("/api/products/" + route.params.id);
    void visit(p.value);
    void recommendations(p.value.id);
    if (p.value.seller) void loadOtherProducts(p.value.seller.id, p.value.id);
  } catch (e) {
    error.value = errorText(e);
  }
}
async function reserve() {
  if (!auth.user) {
    await router.push({ path: "/login", query: { next: route.fullPath } });
    return;
  }
  if (!hasRole("USER")) return;
  busy.value = true;
  try {
    const result = await api<ReservationDetail>("/api/reservations", "POST", {
      productId: p.value!.id,
      requestMessage: message.value || null,
    });
    ElMessage.success("预约已提交，等待卖家处理");
    await router.push("/trades/" + result.summary.id);
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
async function delist() {
  try {
    const { value } = await ElMessageBox.prompt(
      "请说明平台下架原因",
      "平台下架",
      {
        inputType: "textarea",
        inputValidator: (v) =>
          (!!v?.trim() && v.length <= 1000) || "请填写1—1000字的原因",
        confirmButtonText: "确认下架",
        cancelButtonText: "取消",
      },
    );
    await api("/api/admin/products/" + p.value!.id + "/force-delist", "POST", {
      reason: value,
    });
    ElMessage.success("已下架");
    await router.replace("/");
  } catch (e) {
    if (e !== "cancel" && e !== "close") ElMessage.error(errorText(e));
  }
}
onMounted(load);
</script>
<template>
  <RouterLink
    v-if="
      typeof route.query.store === 'string' &&
      /^\/people\/\d+(\?|$)/.test(route.query.store)
    "
    :to="route.query.store"
    class="back-link"
    >返回卖家主页</RouterLink
  >
  <RouterLink v-else :to="{ path: '/', query: route.query }" class="back-link"
    >返回商品大厅</RouterLink
  ><el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div v-if="p" class="detail-layout">
    <section>
      <div class="detail-photo">
        <SecureImage :src="p.images?.[photo]?.imageUrl" :alt="p.title" />
      </div>
      <div class="photo-thumbs">
        <button
          v-for="(image, index) in p.images"
          :key="image.id"
          :class="{ selected: photo === index }"
          :aria-label="'查看第' + (index + 1) + '张图片'"
          @click="photo = index"
        >
          <SecureImage :src="image.imageUrl" :alt="p.title" />
        </button>
      </div>
      <div class="panel section-gap">
        <h2>物品说明</h2>
        <p class="prose">{{ p.description }}</p>
        <dl class="detail-facts">
          <dt>瑕疵说明</dt>
          <dd>{{ p.defects || "卖家未填写" }}</dd>
          <dt>使用情况</dt>
          <dd>{{ p.usageDescription || "卖家未填写" }}</dd>
          <dt>维修记录</dt>
          <dd>{{ p.repairHistory || "卖家未填写" }}</dd>
        </dl>
      </div>
    </section>
    <aside class="panel purchase-panel">
      <span class="eyebrow">{{ p.category?.name }}</span>
      <h1>{{ p.title }}</h1>
      <div class="price">{{ tradePrice(p.price, p.intentType) }}</div>
      <div v-if="p.intentType === 'SALE'" class="deal-actions">
        <span class="deal-tag">{{
          p.pricing?.negotiable ? "支持议价" : "一口价"
        }}</span><OfferDialog
          v-if="
            pricePart &&
            p.pricing?.negotiable &&
            p.availability === 'FREE' &&
            !mine &&
            hasRole('USER')
          "
          :parts="[pricePart]"
          :seller="p.seller?.displayName"
          :quality="p.conditionCode"
        />
      </div>
      <span class="deal-caption"
        >交付 ·
        {{ deliveryLabel(p.pricing?.deliveryMode) }}，地点和邮费另议。</span
      >
      <p class="deal-caption" v-if="p.pricing?.offerNote">
        {{ p.pricing.offerNote }}
      </p>
      <div class="tag-row">
        <span class="plain-tag">{{
          conditions[p.conditionCode]
        }}</span><StateTag :value="p.availability" />
      </div>
      <div class="engage">
        <small v-if="stats"
          >{{ stats.views }} 浏览 · {{ stats.favorites }} 收藏</small
        >
        <el-button v-if="countFailed" text @click="visit(p)"
          >重试互动数据</el-button
        >
        <FavoriteButton
          v-if="stats && !mine"
          :id="p.id"
          :saved="stats.favorite"
          @change="
            (next) => {
              if (stats) {
                stats.favorite = next;
                stats.favorites += next ? 1 : -1;
                stats.alert = false;
              }
            }
          "
        />
        <ProductShare :product="p" />
      </div>
      <el-switch
        v-if="stats?.favorite && p.intentType === 'SALE'"
        :model-value="stats.alert"
        :loading="alertBusy"
        active-text="降价时通知我"
        @change="toggleAlert"
      />
      <p class="location">{{ p.locationText }}</p>
      <div class="seller-card">
        <ReportEntry
          v-if="!mine"
          kind="PRODUCT"
          :target="String(p.id)"
          :key="p.id"
        />
        <div>
          <PersonLink
            v-if="p.seller"
            :id="p.seller.id"
            :fallback="p.seller.displayName"
          />
          <p class="seller-trust">{{ sellerTrust(p, "detail") }}</p>
        </div>
        <ContactLink
          v-if="p.seller"
          :peer="p.seller.id"
          :product="p.id"
        /><FollowButton v-if="p.seller" :id="p.seller.id" />
      </div>
      <p v-if="p.intentType" class="small-note">
        {{ intentLabel(p.intentType)
        }}<span v-if="p.exchangeTerms"> · 交换条件：{{ p.exchangeTerms }}</span>
      </p>
      <template v-if="mine"
        ><RouterLink :to="'/manage/' + p.id" class="button-link full-width"
          >管理这件物品</RouterLink
        ></template
      ><template v-else>
        <el-input
          v-if="
            p.intentType !== 'EXCHANGE' &&
            p.availability === 'FREE' &&
            (!auth.user || hasRole('USER'))
          "
          v-model="message"
          type="textarea"
          :rows="3"
          placeholder="给卖家留言（可选）"
          maxlength="1000"
          aria-label="预约留言"
        /><el-button
          v-if="p.intentType !== 'EXCHANGE' && (!auth.user || hasRole('USER'))"
          type="primary"
          size="large"
          class="full-width section-gap"
          :disabled="p.availability !== 'FREE'"
          :loading="busy"
          @click="reserve"
          >{{
            p.availability === "FREE"
              ? auth.user
                ? p.pricing?.negotiable
                  ? "原价预约"
                  : "发起预约"
                : "登录后预约"
              : "已被预约"
          }}</el-button
        ></template
      >
      <el-button
        v-if="!mine && hasRole('USER') && p.intentType !== 'EXCHANGE'"
        class="full-width section-gap"
        :loading="busy"
        @click="joinWaitlist"
        >加入候补</el-button
      >
      <el-button
        v-if="
          !mine &&
          hasRole('USER') &&
          p.intentType !== 'EXCHANGE' &&
          p.availability === 'FREE'
        "
        class="full-width section-gap"
        :loading="busy"
        @click="openBundle"
        >组合预约同卖家物品</el-button
      >
      <el-button
        v-if="!mine && hasRole('USER') && p.availability === 'FREE'"
        class="full-width section-gap"
        @click="
          router.push({ path: '/exchanges/new', query: { target: p.id } })
        "
        >用我的物品提出换物</el-button
      >
      <RouterLink
        v-if="
          p.intentType === 'EXCHANGE' && p.seller && !mine && hasRole('USER')
        "
        :to="'/exchanges?peer=' + p.seller.id + '&take=' + p.id"
        >多件换物与匹配建议</RouterLink
      >
      <p class="small-note">
        {{
          p.intentType === "EXCHANGE"
            ? "双方接受后整组物品一起占用。"
            : "预约后由卖家在24小时内响应；交接方式由双方共同约定。"
        }}
      </p>
      <el-button v-if="hasRole('ADMIN')" text type="danger" @click="delist"
        >平台下架</el-button
      >
    </aside>
  </div>
  <section
    v-if="otherProducts.length"
    class="section-gap"
    aria-labelledby="other-title"
  >
    <h2 id="other-title">TA 的其他闲置</h2>
    <div class="other-products">
      <RouterLink
        v-for="item in otherProducts"
        :key="item.id"
        :to="{ path: '/products/' + item.id, query: route.query }"
        class="product-card"
      >
        <div class="card-image">
          <SecureImage :src="item.coverImageUrl" :alt="item.title" />
        </div>
        <div class="product-card-body">
          <h3>{{ item.title }}</h3>
          <ContactLink
            v-if="p?.seller"
            :peer="p.seller.id"
            :product="item.id"
            label="咨询"
          />
          <strong>{{ tradePrice(item.price, item.intentType) }}</strong>
        </div>
      </RouterLink>
    </div>
  </section>
  <section
    v-if="similar.length"
    class="section-gap"
    aria-labelledby="similar-title"
  >
    <h2 id="similar-title">相似商品</h2>
    <div class="other-products">
      <article
        v-for="item in similar"
        :key="item.productId"
        class="product-card recommend"
      >
        <FavoriteButton
          v-if="
            recommendCounts[item.productId] &&
            recommendCounts[item.productId].sellerId !== auth.user?.id
          "
          :id="item.productId"
          compact
          :saved="recommendCounts[item.productId].favorite"
          @change="(next) => (recommendCounts[item.productId].favorite = next)"
        />
        <RouterLink
          :to="{ path: '/products/' + item.productId, query: route.query }"
        >
          <div class="card-image">
            <SecureImage :src="item.coverImageUrl" :alt="item.title" />
          </div>
          <div class="product-card-body">
            <h3>{{ item.title }}</h3>
            <ContactLink :product="item.productId" label="咨询" />
            <strong>{{ tradePrice(item.price, item.intentType) }}</strong>
          </div>
        </RouterLink>
      </article>
    </div>
  </section>
  <el-dialog v-model="bundleOpen" title="组合预约" width="min(36rem, 94vw)">
    <p v-if="p">已选 {{ p.title }}。再选 1–4 件同卖家的物品。</p>
    <el-select
      v-if="options.length"
      v-model="selected"
      multiple
      filterable
      :multiple-limit="4"
      aria-label="选择同卖家的物品"
      class="full-width"
    >
      <el-option
        v-for="item in options"
        :key="item.id"
        :value="item.id"
        :label="item.title + ' · ' + tradePrice(item.price, item.intentType)"
      />
    </el-select>
    <el-empty v-else description="该卖家暂无其他可组合预约的物品" />
    <p v-if="bundle" role="status">
      共 {{ bundle.ids.length }} 件，标价合计 ¥{{
        money(bundle.price)
      }}。提交后整组一起预约、取消和完成。
    </p>
    <template #footer>
      <OfferDialog
        v-if="bundle && groupParts.some((p) => p.bundleOffer)"
        :parts="groupParts"
        label="打包议价"
      />
      <el-button @click="bundleOpen = false">取消</el-button>
      <el-button
        type="primary"
        :disabled="!bundle"
        :loading="busy"
        @click="reserveBundle"
        >提交组合预约</el-button
      >
    </template>
  </el-dialog>
  <el-skeleton v-if="!p && !error" :rows="8" animated />
</template>

<style scoped>
.recommend {
  position: relative;
}
.engage {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 14px;
  color: #3b644d;
}
.seller-card .seller-trust {
  color: #365f49;
}
.other-products {
  display: flex;
  gap: 16px;
  overflow-x: auto;
  padding: 6px 2px 14px;
  scroll-snap-type: x proximity;
}
.other-products .product-card {
  flex: 0 0 min(210px, 70vw);
  min-width: 0;
  scroll-snap-align: start;
}
</style>
