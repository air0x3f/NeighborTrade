<script setup lang="ts">
import SwapCentre from "../components/SwapCentre.vue";
import ContactLink from "../components/ContactLink.vue";

import { ref, reactive, computed, onMounted, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, asId } from "../core/api";
import { ownedProducts } from "../core/owned-products";
import { auth } from "../core/auth";
import { date, errorText, intentLabel, conditions } from "../core/display";
import type { Id, Product, Page, Photo } from "../core/models";
import SecureImage from "../components/SecureImage.vue";
import StateTag from "../components/StateTag.vue";
import TradeView from "./TradeView.vue";
import { deliveryLabel } from "../core/delivery";
interface Snapshot {
  deliveryMode?: string;
  id: Id;
  productId: string;
  conditionCode: string;
  side: string;
  intentType?: string;
  exchangeTerms?: string;
  title: string;
  description: string;
  defects?: string;
  images: Photo[];
}
interface Exchange {
  id: Id;
  status: string;
  proposerId: Id;
  counterpartyId: Id;
  offeredTitle?: string;
  targetTitle?: string;
  offerMessage: string;
  expiresAt: string;
  firstReservationId?: Id;
  chainId?: string;
  turn?: number;
  preference?: string;
  versions?: { id: string; turn: number }[];
  previousItems?: { productId: string; title: string }[];
  snapshots: Snapshot[];
}
const route = useRoute(),
  router = useRouter(),
  busy = ref(false),
  error = ref("");
const rows = ref<Exchange[]>([]),
  listPage = ref(1),
  listTotal = ref(0),
  record = ref<Exchange | null>(null),
  own = ref<Product[]>([]),
  target = ref<Product | null>(null);
const mode = computed(() =>
  route.name === "exchange-new" ? "new" : route.params.id ? "detail" : "list",
);
const form = reactive({
  offeredProductId: "",
  message: "希望用这件物品交换，请查看商品资料与图片。",
  idempotencyKey: crypto.randomUUID(),
});
const canChoose = computed(() =>
  own.value.filter(
    (p) =>
      p.auditStatus === "APPROVED" &&
      p.listingStatus === "LISTED" &&
      (!p.availability || p.availability === "FREE"),
  ),
);
async function load() {
  try {
    if (mode.value === "new") {
      const id = asId(route.query.target);
      [target.value, own.value] = await Promise.all([
        api<Product>("/api/products/" + id),
        ownedProducts(),
      ]);
    } else if (mode.value === "detail")
      record.value = await api<Exchange>(
        "/api/exchanges/" + asId(route.params.id),
      );
    else {
      const result = await api<Page<Exchange>>(
        "/api/my/exchanges?page=" + (listPage.value - 1) + "&size=20",
      );
      rows.value = result.content;
      listTotal.value = result.totalElements;
    }
    error.value = "";
  } catch (e) {
    error.value = errorText(e);
  }
}
async function create() {
  if (!form.offeredProductId || !form.message.trim() || !target.value)
    return ElMessage.warning("请选择自己的物品，并填写换物说明");
  busy.value = true;
  try {
    const id = await api<Id>("/api/exchanges", "POST", {
      ...form,
      targetProductId: target.value.id,
    });
    await router.push("/exchanges/" + id);
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
async function act(action: string) {
  if (!record.value || busy.value) return;
  try {
    await ElMessageBox.confirm(
      action === "accept"
        ? "接受后清单内全部商品会同时占用；后续取消和完成均按整笔换物处理。"
        : "确认结束这个尚未接受的换物提案？",
      "确认操作",
      { type: "warning" },
    );
  } catch {
    return;
  }
  busy.value = true;
  try {
    await api("/api/exchanges/" + record.value.id + "/" + action, "POST");
    await load();
    ElMessage.success("操作成功");
  } catch (e) {
    ElMessage.error(errorText(e));
    await load();
  } finally {
    busy.value = false;
  }
}
onMounted(load);
watch(
  () => route.fullPath,
  () => {
    record.value = null;
    void load();
  },
);
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">以物换物</span>
    <h1>
      {{
        mode === "new"
          ? "提出换物提案"
          : mode === "detail"
            ? "整笔换物"
            : "我的换物"
      }}
    </h1>
    <p>
      双方各选一至五件。接受时同时占用全部商品，共同约定、共同取消、共同完成；平台不提供支付或物流托管。
    </p>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <SwapCentre v-if="mode === 'list'" :key="route.fullPath" />
  <section v-if="mode === 'new' && target" class="panel">
    <h2>想交换的物品：{{ target.title }}</h2>
    <el-form label-position="top" @submit.prevent="create">
      <el-form-item label="用我的哪件物品交换" required
        ><el-select
          v-model="form.offeredProductId"
          placeholder="选择已审核上架且未被占用的物品"
          filterable
        >
          <el-option
            v-for="p in canChoose"
            :key="p.id"
            :label="p.title"
            :value="p.id" /></el-select
      ></el-form-item>
      <p v-if="!canChoose.length" class="muted">
        暂无可选物品，请先发布商品、通过审核并上架。<RouterLink
          to="/my/products"
          >管理我的商品</RouterLink
        >
      </p>
      <el-form-item label="换物说明" required
        ><el-input
          v-model="form.message"
          type="textarea"
          :rows="3"
          maxlength="2000"
          show-word-limit
      /></el-form-item>
      <p class="small-note">
        提案保留24小时；对方接受前不会占用两件商品。任何一件商品资料变化或被预约，都需要重新核对后再提出新提案。
      </p>
      <el-button type="primary" native-type="submit" :loading="busy"
        >发送换物提案</el-button
      >
    </el-form>
  </section>
  <section v-else-if="mode === 'list'" class="panel">
    <el-empty
      v-if="!rows.length && !error"
      description="暂无换物提案，可从商品详情提出换物"
    />
    <article v-for="row in rows" :key="row.id" class="section-gap">
      <h2>
        <RouterLink :to="'/exchanges/' + row.id"
          >{{ row.offeredTitle }} ⇄ {{ row.targetTitle }}</RouterLink
        >
      </h2>
      <StateTag :value="row.status" />
      <p>{{ row.offerMessage }}</p>
      <p class="muted">提案响应截止：{{ date(row.expiresAt) }}</p>
    </article>
    <el-pagination
      v-if="listTotal > 20"
      v-model:current-page="listPage"
      :total="listTotal"
      :page-size="20"
      layout="prev, pager, next"
      @current-change="load"
    />
  </section>
  <template v-else-if="record">
    <section class="panel">
      <ContactLink
        :peer="
          record.proposerId === auth.user?.id
            ? record.counterpartyId
            : record.proposerId
        "
        :trade="record.firstReservationId || undefined"
        label="联系换物方"
      /><StateTag :value="record.status" />
      <div v-if="record.chainId">
        <p>第 {{ record.turn }} 版 · {{ deliveryLabel(record.preference) }}</p>
        <RouterLink
          v-for="v in record.versions"
          :key="v.id"
          :to="'/exchanges/' + v.id"
        >
          第 {{ v.turn }} 版
        </RouterLink>
        <p v-if="record.previousItems">
          新增
          {{
            record.snapshots
              .filter(
                (s) =>
                  !record?.previousItems?.some(
                    (i) => i.productId === s.productId,
                  ),
              )
              .map((s) => s.title)
              .join("、") || "无"
          }}
          · 移除
          {{
            record.previousItems
              .filter(
                (i) =>
                  !record?.snapshots.some((s) => s.productId === i.productId),
              )
              .map((i) => i.title)
              .join("、") || "无"
          }}
        </p>
        <RouterLink
          v-if="
            record.status === 'OFFERED' &&
            auth.user?.id === record.counterpartyId
          "
          :to="'/exchanges?counter=' + record.id"
          >调整组合并提出新版本</RouterLink
        >
      </div>
      <p>{{ record.offerMessage }}</p>
      <p class="muted">提案响应截止：{{ date(record.expiresAt) }}</p>
      <div v-if="record.status === 'OFFERED'" class="button-row">
        <el-button
          v-if="auth.user?.id === record.counterpartyId"
          type="primary"
          :loading="busy"
          @click="act('accept')"
          >接受整笔换物</el-button
        >
        <el-button
          v-if="auth.user?.id === record.counterpartyId"
          :disabled="busy"
          @click="act('reject')"
          >拒绝提案</el-button
        >
        <el-button
          v-if="auth.user?.id === record.proposerId"
          :disabled="busy"
          @click="act('withdraw')"
          >撤回提案</el-button
        >
      </div>
    </section>
    <div class="stat-grid section-gap">
      <section v-for="s in record.snapshots" :key="s.id" class="panel">
        <p class="muted">
          {{ s.side === "OFFERED" ? "提案人提供的物品" : "对方提供的物品" }} ·
          提案时快照 · {{ conditions[s.conditionCode] || "未注明" }}
        </p>
        <h2>{{ s.title }}</h2>
        <p v-if="record.status === 'OFFERED'">
          交付 · {{ deliveryLabel(s.deliveryMode) }}，具体地点和费用另议。
        </p>
        <p class="pre-wrap">{{ s.description }}</p>
        <p v-if="s.intentType">提案时意向：{{ intentLabel(s.intentType) }}</p>
        <p v-if="s.exchangeTerms">交换条件：{{ s.exchangeTerms }}</p>
        <p v-if="s.defects">瑕疵：{{ s.defects }}</p>
        <div class="image-strip">
          <SecureImage
            v-for="image in s.images"
            :key="image.id"
            :src="image.imageUrl"
            private
            :alt="s.title"
          />
        </div>
      </section>
    </div>
    <TradeView
      v-if="record.firstReservationId"
      :key="record.firstReservationId"
      :reservation-id="record.firstReservationId"
      @changed="load"
    />
  </template>
</template>
<style scoped>
.image-strip {
  display: flex;
  gap: 12px;
  overflow-x: auto;
  margin-top: 16px;
}
.image-strip :deep(.secure-image) {
  min-width: 140px;
  width: 140px;
  height: 140px;
}
.pre-wrap {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
