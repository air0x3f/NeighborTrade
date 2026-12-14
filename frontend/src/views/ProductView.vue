<script setup lang="ts">
import { ref, onMounted, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, query } from "../core/api";
import { bundleSummary } from "../core/bundle";
import { auth, hasRole } from "../core/auth";
import { money, tradePrice, conditions, errorText, intentLabel } from "../core/display";
import type { Product, Page, RatingSummary, ReservationDetail } from "../core/models";
import SecureImage from "../components/SecureImage.vue";
import StateTag from "../components/StateTag.vue";
const route = useRoute(),
  router = useRouter(),
  p = ref<Product | null>(null),
  otherProducts = ref<Product[]>([]),
  rating = ref<RatingSummary | null>(null),
  error = ref(""),
  busy = ref(false),
  photo = ref(0),
  message = ref("");
const mine = computed(() => auth.user?.id === p.value?.seller?.id);
type BundleOption = { id: string; title: string; price: number; intentType: string };
const bundleOpen = ref(false);
const options = ref<BundleOption[]>([]);
const selected = ref<string[]>([]);
const bundle = computed(() => bundleSummary(p.value, options.value, selected.value));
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
    if (p.value.seller) void loadOtherProducts(p.value.seller.id, p.value.id);
    if (p.value.seller)
      rating.value = await api<RatingSummary>(
        "/api/users/" + p.value.seller.id + "/review-summary",
      );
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
  <RouterLink :to="{ path: '/', query: route.query }" class="back-link">返回商品大厅</RouterLink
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
      <div class="tag-row">
        <span class="plain-tag">{{
          conditions[p.conditionCode]
        }}</span><StateTag :value="p.availability" />
      </div>
      <p class="location">{{ p.locationText }}</p>
      <div class="seller-card">
        <span class="avatar">{{ p.seller?.displayName.slice(0, 1) }}</span>
        <div>
          <strong>{{ p.seller?.displayName }}</strong>
          <p>
            {{
              rating?.totalCount
                ? `${rating.averageRating} 分 · ${rating.totalCount} 条评价`
                : "暂无交易评价"
            }}
          </p>
        </div>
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
                ? "发起预约"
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
      <p class="small-note">
        {{
          p.intentType === "EXCHANGE"
            ? "请登录后提出完整换物提案；对方接受时两件物品一起占用。"
            : "预约后由卖家在24小时内响应；交接方式由双方共同约定。"
        }}
      </p>
      <el-button v-if="hasRole('ADMIN')" text type="danger" @click="delist"
        >平台下架</el-button
      >
    </aside>
  </div>
  <section v-if="otherProducts.length" class="section-gap" aria-labelledby="other-title">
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
          <strong>{{ tradePrice(item.price, item.intentType) }}</strong>
        </div>
      </RouterLink>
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
      共 {{ bundle.ids.length }} 件，标价合计 ¥{{ money(bundle.price) }}。提交后整组一起预约、取消和完成。
    </p>
    <template #footer>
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
