<script setup lang="ts">
import MeetPanel from "../components/MeetPanel.vue";
import { fits } from "../core/local";
import ContactLink from "../components/ContactLink.vue";

import ReviewCenter from "../components/ReviewCenter.vue";
import PersonLink from "../components/PersonLink.vue";
import { ref, reactive, computed, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api } from "../core/api";
import { useClock } from "../core/clock";
import { eventWindow } from "../core/handover";
import { auth } from "../core/auth";
import {
  date,
  utcDate,
  tradePrice,
  errorText,
  intentLabel,
} from "../core/display";
import type {
  ReservationDetail,
  Arrangement,
  Cancellation,
  Completion,
} from "../core/models";
import SecureImage from "../components/SecureImage.vue";
import TradeProof from "../components/TradeProof.vue";
import StateTag from "../components/StateTag.vue";
const props = defineProps<{ reservationId?: string }>();
type HandoverEvent = {
  id: string;
  actorId: string;
  versionNo: number;
  eventType: string;
  recordedAt: string;
  notes: string | null;
  outcome: string | null;
};
const handoverEvents = ref<HandoverEvent[]>([]);
const bundleItems = ref<ReservationDetail[]>([]);
const emit = defineEmits<{ changed: [] }>();
const router = useRouter();
const route = useRoute(),
  id = props.reservationId || String(route.params.id),
  base = "/api/reservations/" + id,
  detail = ref<ReservationDetail | null>(null),
  arrangements = ref<Arrangement[]>([]),
  cancels = ref<Cancellation[]>([]),
  completion = ref<Completion | null>(null),
  busy = ref(false),
  loading = ref(false),
  error = ref(""),
  tab = ref("arrangements"),
  proposalOpen = ref(false);
const constraint = ref<string>();
const form = reactive({
  tradeMethod: "IN_PERSON",
  handoverAt: null as Date | null,
  handoverEndAt: null as Date | null,
  spotId: "",
  handoverLocation: "",
  shippingAddress: "",
  contactNote: "",
  importantTerms: "",
  notes: "",
});
const mineBuyer = computed(
    () => auth.user?.id === detail.value?.summary.buyerId,
  ),
  accepted = computed(() => detail.value?.summary.status === "ACCEPTED"),
  pending = computed(() =>
    arrangements.value.some((a) => a.status === "PENDING_CONFIRMATION"),
  );
const blockLabels: Record<string, string> = {
  RESERVATION_NOT_ACCEPTED: "当前预约状态不支持确认完成",
  PRODUCT_NOT_LISTED: "物品状态暂不支持完成",
  CANCELLATION_PENDING: "请先处理取消协商",
  NO_CONFIRMED_ARRANGEMENT: "请先由双方确认交易约定",
  TRADE_PROPOSAL_PENDING: "请先处理待确认的新提案",
  ALREADY_COMPLETED: "交易已完成，可以留下评价",
};
const eventLabels: Record<string, string> = {
  CHECK_IN: "签到",
  NO_SHOW: "未到场说明",
  REVIEW: "平台复核",
  SUPPORTED: "有材料支持",
  NOT_SUPPORTED: "材料不支持",
  INSUFFICIENT: "材料不足",
};
const spots = ref<any[]>([]);
onMounted(async () => {
  try {
    for (let page = 0; ; page++) {
      const a = await api<any[]>("/api/spaces/spots?page=" + page);
      spots.value.push(...a.slice(0, 20));
      if (a.length < 21) break;
    }
  } catch (e) {
    ElMessage.warning(errorText(e));
  }
});
const effectiveSlot = computed(() =>
  arrangements.value.find(
    (a) =>
      a.status === "CONFIRMED" && a.tradeMethod === "IN_PERSON" && a.handoverAt,
  ),
);

const now = useClock();
const windowState = computed(
  () => effectiveSlot.value && eventWindow(effectiveSlot.value, now.value),
);

async function handoverAction(type: "CHECK_IN" | "NO_SHOW") {
  const slot = effectiveSlot.value;
  if (!slot || busy.value) return;
  const notes =
    type === "NO_SHOW"
      ? await reason("提交未到场说明", "请说明当时的情况。平台会核对记录。")
      : null;
  if (type === "NO_SHOW" && notes === null) return;
  await mutate(base + "/handover-events", {
    arrangementId: slot.id,
    type,
    notes,
  });
}
async function load() {
  loading.value = true;
  try {
    if (!props.reservationId) {
      const exchange = await api<string | null>(base + "/exchange");
      if (exchange) {
        await router.replace("/exchanges/" + exchange);
        return;
      }
      bundleItems.value = await api<ReservationDetail[]>(base + "/bundle");
      const primary = bundleItems.value[0]?.summary.id;
      if (primary && primary !== id) {
        await router.replace("/trades/" + primary);
        return;
      }
    }
    const data = await api<ReservationDetail>(base);
    detail.value = data;
    [
      arrangements.value,
      cancels.value,
      completion.value,
      handoverEvents.value,
    ] = await Promise.all([
      api<Arrangement[]>(base + "/trade-arrangements"),
      api<Cancellation[]>(base + "/cancellation-requests"),
      api<Completion>(base + "/completion-confirmations"),
      api<HandoverEvent[]>(base + "/handover-events"),
    ]);
    error.value = "";
    emit("changed");
  } catch (e) {
    error.value = errorText(e);
  } finally {
    loading.value = false;
  }
}
async function mutate(path: string, body?: unknown) {
  if (busy.value) return;
  busy.value = true;
  try {
    await api(path, "POST", body);
    ElMessage.success("操作成功");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
    await load();
  } finally {
    busy.value = false;
  }
}
async function reason(title: string, tip: string): Promise<string | null> {
  try {
    const { value } = await ElMessageBox.prompt(tip, title, {
      inputType: "textarea",
      inputValidator: (v) =>
        (!!v?.trim() && v.length <= 1000) || "请填写1—1000字",
      confirmButtonText: "确认",
      cancelButtonText: "取消",
    });
    return value;
  } catch {
    return null;
  }
}
async function pendingAction(action: string) {
  if (action === "accept") {
    try {
      await ElMessageBox.confirm(
        "接受后，商品将继续为此预约保留。",
        "接受预约",
        { confirmButtonText: "接受", cancelButtonText: "取消" },
      );
      await mutate("/api/seller/reservations/" + id + "/accept");
    } catch {}
  } else {
    const value = await reason(
      action === "reject" ? "拒绝预约" : "撤回预约",
      "请填写原因",
    );
    if (value !== null)
      await mutate(
        action === "reject"
          ? "/api/seller/reservations/" + id + "/reject"
          : base + "/withdraw",
        action === "reject" ? { message: value } : { reason: value },
      );
  }
}
function openProposal() {
  const current = arrangements.value.find((a) => a.status === "CONFIRMED");
  Object.assign(form, {
    tradeMethod:
      current?.tradeMethod ||
      (constraint.value === "MAIL" ? "MAIL" : "IN_PERSON"),
    handoverAt: utcDate(current?.handoverAt),
    handoverEndAt: utcDate(current?.handoverEndAt),
    spotId: "",
    handoverLocation: current?.handoverLocation || "",
    shippingAddress: current?.shippingAddress || "",
    contactNote: current?.contactNote || "",
    importantTerms: current?.importantTerms || "",
    notes: current?.notes || "",
  });
  proposalOpen.value = true;
}
function methodChanged() {
  if (form.tradeMethod === "MAIL") {
    form.handoverLocation = "";
    form.handoverEndAt = null;
  } else form.shippingAddress = "";
}
async function submitProposal() {
  if (
    (form.tradeMethod === "IN_PERSON" && !form.handoverLocation.trim()) ||
    (form.tradeMethod === "MAIL" && !form.shippingAddress.trim())
  ) {
    ElMessage.warning("请填写交接地点或邮寄地址");
    return;
  }
  if (
    form.tradeMethod === "IN_PERSON" &&
    (!form.handoverAt ||
      !form.handoverEndAt ||
      form.handoverEndAt <= form.handoverAt)
  ) {
    ElMessage.warning("请选择交接开始和结束时间，结束时间应晚于开始时间");
    return;
  }
  if (busy.value) return;
  busy.value = true;
  try {
    await api(base + "/trade-arrangements", "POST", {
      ...form,
      spotId:
        form.tradeMethod === "IN_PERSON" && form.spotId ? form.spotId : null,
      handoverAt: form.handoverAt?.toISOString() || null,
      handoverEndAt: form.handoverEndAt?.toISOString() || null,
      expectedLatestVersion: Math.max(
        0,
        ...arrangements.value.map((a) => a.versionNo),
      ),
    });
    proposalOpen.value = false;
    ElMessage.success("约定已保存，请查看确认状态");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
    await load();
  } finally {
    busy.value = false;
  }
}
async function confirmAgreement(a: Arrangement) {
  try {
    await ElMessageBox.confirm(
      "请确认已阅读本版本的交接方式、时间、地址及重要事项。",
      "确认交易约定",
      { confirmButtonText: "我确认此版本", cancelButtonText: "暂不确认" },
    );
    await mutate("/api/trade-arrangements/" + a.id + "/confirm");
  } catch {}
}
async function rejectAgreement(a: Arrangement) {
  const value = await reason(
    a.createdBy === auth.user?.id ? "撤回约定提案" : "拒绝约定提案",
    "请说明原因，已生效旧版本会继续保留",
  );
  if (value !== null)
    await mutate("/api/trade-arrangements/" + a.id + "/reject", {
      reason: value,
    });
}
async function requestCancellation() {
  const value = await reason(
    "申请协商取消",
    "请说明取消原因；需要对方同意，不会立即释放商品",
  );
  if (value !== null) {
    await mutate(base + "/cancellation-requests", { reason: value });
    tab.value = "cancellation";
  }
}
async function cancellationAction(c: Cancellation, action: string) {
  if (action === "approve") {
    try {
      await ElMessageBox.confirm(
        "同意后预约将被取消，商品不再为本次交易保留。",
        "同意取消",
        { confirmButtonText: "同意取消", cancelButtonText: "返回" },
      );
      await mutate("/api/cancellation-requests/" + c.id + "/approve");
    } catch {}
  } else {
    const value = await reason(
      action === "withdraw" ? "撤回取消申请" : "拒绝取消申请",
      "请说明处理原因，预约将恢复为已接受状态",
    );
    if (value !== null)
      await mutate("/api/cancellation-requests/" + c.id + "/" + action, {
        note: value,
      });
  }
}
async function confirmCompletion() {
  const context = completion.value?.confirmationContext;
  if (!context) return;
  try {
    await ElMessageBox.confirm(
      "请仅在物品已实际交接、并核对无误后确认。双方确认后，交易将完成且商品标为已售。",
      "确认交易完成",
      {
        confirmButtonText: "已交接，确认完成",
        cancelButtonText: "暂不确认",
        type: "warning",
      },
    );
    await mutate(base + "/completion-confirmations", {
      expectedContext: context,
    });
  } catch {}
}
async function dispute() {
  const note = await reason(
    "申请平台处理",
    "请客观说明争议事实。平台会分别给予双方说明和举证机会。",
  );
  if (!note) return;
  busy.value = true;
  try {
    const c = await api<string>("/api/cases", "POST", {
      reservationId: id,
      title: "交易争议申请",
      reason: note,
    });
    await router.push("/governance/cases/" + c);
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
onMounted(load);
</script>
<template>
  <RouterLink v-if="!props.reservationId" to="/trades" class="back-link"
    >返回预约与交易</RouterLink
  ><el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div v-if="detail" v-loading="loading">
    <section v-if="bundleItems.length" class="panel section-gap">
      <h2>组合预约的物品</h2>
      <p>下方预约、交接、取消与完成操作作用于整组物品。</p>
      <details
        v-for="item in bundleItems"
        :key="item.summary.id"
        class="section-gap"
      >
        <summary>
          {{ item.snapshot.title }} ·
          {{ tradePrice(item.snapshot.price, item.snapshot.intentType) }}
        </summary>
        <p class="muted">预约快照 · {{ date(item.snapshot.capturedAt) }}</p>
        <p class="prose">{{ item.snapshot.description }}</p>
        <div v-if="item.snapshot.images?.length" class="photo-thumbs">
          <div v-for="photo in item.snapshot.images" :key="photo.id">
            <SecureImage :src="photo.imageUrl" :alt="item.snapshot.title" />
          </div>
        </div>
      </details>
    </section>
    <section class="panel section-gap">
      <p v-if="props.reservationId">
        以下约定、取消、完成与评价均针对整笔换物，清单内全部商品同时处理。
      </p>
      <div class="button-row">
        <el-button
          v-if="['ACCEPTED', 'COMPLETED'].includes(detail.summary.status)"
          :disabled="busy"
          @click="dispute"
          >申请平台处理</el-button
        >
        <RouterLink to="/governance" class="button-link secondary"
          >查看案件、证据与申诉</RouterLink
        >
      </div>
    </section>
    <MeetPanel
      v-if="effectiveSlot"
      :key="String(id) + effectiveSlot.id"
      :root="String(id)"
      :arrangement="String(effectiveSlot.id)"
      :enabled="accepted && windowState?.action === 'CHECK_IN'"
    />
    <section
      v-if="effectiveSlot || handoverEvents.length"
      class="panel section-gap"
    >
      <h2>交接签到与说明</h2>
      <p v-if="effectiveSlot">
        签到从开始前 15 分钟开放，结束后可在 48 小时内提交未到场说明。
      </p>
      <div
        v-if="
          effectiveSlot &&
          ['ACCEPTED', 'CANCEL_PENDING', 'PLATFORM_REVIEW'].includes(
            detail.summary.status,
          )
        "
        class="button-row"
      >
        <span class="muted"
          >{{ windowState?.text }}（按本机时间提示，以服务器为准）</span
        >
        <el-button
          :disabled="busy || windowState?.action !== 'CHECK_IN'"
          @click="handoverAction('CHECK_IN')"
          >记录我的签到</el-button
        >
        <el-button
          :disabled="busy || windowState?.action !== 'NO_SHOW'"
          @click="handoverAction('NO_SHOW')"
          >提交未到场说明</el-button
        >
      </div>
      <article
        v-for="event in handoverEvents"
        :key="event.id"
        class="notice-row"
      >
        <div>
          <strong
            >{{ eventLabels[event.eventType] }} · 约定版本
            {{ event.versionNo }}</strong
          >
          <p>
            {{ date(event.recordedAt) }} ·
            {{
              event.eventType === "REVIEW"
                ? "平台"
                : event.actorId === auth.user?.id
                  ? "本人"
                  : "对方"
            }}{{ event.outcome ? " · " + eventLabels[event.outcome] : "" }}
          </p>
          <p v-if="event.notes" class="pre-wrap">{{ event.notes }}</p>
        </div>
      </article>
    </section>
    <div class="page-heading">
      <div>
        <span class="eyebrow">{{
          mineBuyer ? "我预约的物品" : "我发布的物品"
        }}</span>
        <ContactLink
          :peer="
            detail.summary.buyerId === auth.user?.id
              ? detail.summary.sellerId
              : detail.summary.buyerId
          "
          :trade="detail.summary.id"
          label="联系对方"
        />
        <h1>{{ detail.summary.productTitle }}</h1>
        <p>
          <PersonLink
            :id="detail.summary.buyerId"
            :fallback="detail.summary.buyerDisplayName"
          />
          与
          <PersonLink
            :id="detail.summary.sellerId"
            :fallback="detail.summary.sellerDisplayName"
          />
          ·
          {{
            tradePrice(detail.summary.productPrice, detail.snapshot.intentType)
          }}
        </p>
      </div>
      <StateTag :value="detail.summary.status" />
    </div>
    <TradeProof
      @constraint="constraint = $event"
      :key="detail.summary.id + detail.summary.status"
      :id="detail.summary.id"
    />
    <div
      v-if="detail.summary.status === 'PENDING'"
      class="panel decision-banner"
    >
      <div>
        <h2>等待卖家响应</h2>
        <p>响应截止：{{ date(detail.summary.respondByAt) }}</p>
        <p v-if="detail.requestMessage">
          预约留言：{{ detail.requestMessage }}
        </p>
      </div>
      <div class="action-row">
        <template v-if="!mineBuyer"
          ><el-button
            type="primary"
            :disabled="busy"
            @click="pendingAction('accept')"
            >接受预约</el-button
          ><el-button :disabled="busy" @click="pendingAction('reject')"
            >拒绝</el-button
          ></template
        ><el-button v-else :disabled="busy" @click="pendingAction('withdraw')"
          >撤回预约</el-button
        >
      </div>
    </div>
    <el-alert
      v-if="detail.summary.status === 'PLATFORM_REVIEW'"
      title="取消协商已转入平台审查，商品继续保留。本阶段仅展示审查状态。"
      type="warning"
      :closable="false"
    />
    <el-alert
      v-if="detail.closeReason"
      :title="detail.closeReason"
      type="info"
      :closable="false"
    />
    <el-tabs v-model="tab" class="trade-tabs">
      <el-tab-pane label="交易约定" name="arrangements"
        ><div class="panel">
          <div class="section-heading compact">
            <div>
              <h2>交接安排与版本</h2>
              <p>重要事项需双方确认；新版本生效前，旧约定继续有效。</p>
            </div>
            <el-button
              v-if="accepted && !pending"
              type="primary"
              :disabled="busy"
              @click="openProposal"
              >提出交易约定</el-button
            >
          </div>
          <el-empty
            v-if="!arrangements.length"
            description="还没有约定，先与对方明确交接安排"
          /><el-collapse
            ><el-collapse-item
              v-for="a in [...arrangements].reverse()"
              :key="a.id"
              :name="a.id"
              ><template #title
                ><div class="version-title">
                  <strong>版本 {{ a.versionNo }}</strong
                  ><span>{{
                    a.tradeMethod === "MAIL" ? "自行邮寄" : "线下交接"
                  }}</span
                  ><StateTag :value="a.status" /><span
                    v-if="!a.keyChange"
                    class="muted"
                    >仅备注变化</span
                  >
                </div></template
              >
              <dl class="detail-facts">
                <dt>交接时间</dt>
                <dd>
                  {{ date(a.handoverAt)
                  }}<span v-if="a.handoverEndAt">
                    至 {{ date(a.handoverEndAt) }}</span
                  >
                </dd>
                <dt>
                  {{ a.tradeMethod === "MAIL" ? "邮寄地址" : "交接地点" }}
                </dt>
                <dd class="prose">
                  {{
                    a.tradeMethod === "MAIL"
                      ? a.shippingAddress
                      : a.handoverLocation
                  }}
                </dd>
                <dt>联系说明</dt>
                <dd>{{ a.contactNote || "未填写" }}</dd>
                <dt>重要事项</dt>
                <dd class="prose">{{ a.importantTerms || "未填写" }}</dd>
                <dt>备注</dt>
                <dd class="prose">{{ a.notes || "未填写" }}</dd>
              </dl>
              <div class="tag-row">
                <span class="plain-tag"
                  >买家{{ a.buyerConfirmedAt ? "已确认" : "待确认" }}</span
                ><span class="plain-tag"
                  >卖家{{ a.sellerConfirmedAt ? "已确认" : "待确认" }}</span
                >
              </div>
              <p v-if="a.rejectionReason" class="muted">
                拒绝或撤回原因：{{ a.rejectionReason }}
              </p>
              <div
                v-if="accepted && a.status === 'PENDING_CONFIRMATION'"
                class="action-row section-gap"
              >
                <el-button
                  v-if="mineBuyer ? !a.buyerConfirmedAt : !a.sellerConfirmedAt"
                  type="primary"
                  :disabled="busy"
                  @click="confirmAgreement(a)"
                  >确认此约定</el-button
                ><el-button :disabled="busy" @click="rejectAgreement(a)">{{
                  a.createdBy === auth.user?.id ? "撤回提案" : "拒绝提案"
                }}</el-button>
              </div></el-collapse-item
            ></el-collapse
          >
        </div></el-tab-pane
      >
      <el-tab-pane label="取消协商" name="cancellation"
        ><div class="panel">
          <div class="section-heading compact">
            <div>
              <h2>取消需要双方协商</h2>
              <p>通知成功送达后起算48小时；逾期转平台审查，不自动视为同意。</p>
            </div>
            <el-button
              v-if="accepted"
              :disabled="busy"
              @click="requestCancellation"
              >申请协商取消</el-button
            >
          </div>
          <div v-for="c in cancels" :key="c.id" class="history-item">
            <div class="split-line">
              <strong>{{
                c.requestedBy === auth.user?.id
                  ? "我发起的申请"
                  : "对方发起的申请"
              }}</strong><StateTag :value="c.status" />
            </div>
            <p class="prose">{{ c.requestReason }}</p>
            <p class="muted">
              {{
                c.deadlineAt
                  ? "响应截止：" + date(c.deadlineAt)
                  : "通知送达后开始计算响应期限"
              }}
            </p>
            <div
              v-if="
                detail.summary.status === 'CANCEL_PENDING' &&
                c.status === 'PENDING' &&
                !c.escalatedAt
              "
              class="action-row"
            >
              <el-button
                v-if="c.requestedBy === auth.user?.id"
                :disabled="busy"
                @click="cancellationAction(c, 'withdraw')"
                >撤回申请</el-button
              ><template v-else
                ><el-button
                  type="primary"
                  :disabled="busy"
                  @click="cancellationAction(c, 'approve')"
                  >同意取消</el-button
                ><el-button
                  :disabled="busy"
                  @click="cancellationAction(c, 'reject')"
                  >拒绝取消</el-button
                ></template
              >
            </div>
          </div>
          <el-empty v-if="!cancels.length" description="暂无取消申请" /></div
      ></el-tab-pane>
      <el-tab-pane label="完成与评价" name="completion"
        ><div class="panel">
          <h2>实际交接后，再确认完成</h2>
          <p class="muted">
            双方各自确认。约定或协商变化后，需要针对最新状态重新确认。
          </p>
          <div v-if="completion" class="completion-grid">
            <div>
              <span class="eyebrow">买家</span>
              <h3>
                {{ completion.buyerConfirmedAt ? "已确认完成" : "等待确认" }}
              </h3>
              <p>{{ date(completion.buyerConfirmedAt) }}</p>
            </div>
            <div>
              <span class="eyebrow">卖家</span>
              <h3>
                {{ completion.sellerConfirmedAt ? "已确认完成" : "等待确认" }}
              </h3>
              <p>{{ date(completion.sellerConfirmedAt) }}</p>
            </div>
          </div>
          <el-button
            v-if="completion?.canConfirm"
            type="primary"
            :disabled="busy"
            @click="confirmCompletion"
            >确认交易完成</el-button
          >
          <p v-else class="small-note">
            {{
              completion?.blockReason
                ? blockLabels[completion.blockReason] ||
                  "当前状态还不能确认完成，请查看最新约定与协商"
                : "你已确认完成，等待对方确认"
            }}
          </p>
        </div>
        <div class="panel section-gap">
          <h2>交易评价</h2>
          <ReviewCenter
            v-if="detail.summary.status === 'COMPLETED'"
            :reservation="id"
          />
          <p v-else class="muted">双方完成交易后即可评价。</p>
        </div></el-tab-pane
      >
      <el-tab-pane label="预约时物品快照" name="snapshot"
        ><div class="panel">
          <h2>{{ detail.snapshot.title }}</h2>
          <p class="muted">
            预约时保存 · {{ date(detail.snapshot.capturedAt) }} ·
            {{ detail.snapshot.locationText }}
          </p>
          <div class="snapshot-images">
            <SecureImage
              v-for="image in detail.snapshot.images"
              :key="image.id"
              :src="image.url"
              private
              :alt="detail.snapshot.title"
            />
          </div>
          <p class="prose">{{ detail.snapshot.description }}</p>
          <p v-if="detail.snapshot.intentType">
            预约时意向：{{ intentLabel(detail.snapshot.intentType) }}
          </p>
          <p v-if="detail.snapshot.exchangeTerms">
            交换条件：{{ detail.snapshot.exchangeTerms }}
          </p>
        </div></el-tab-pane
      >
    </el-tabs>
    <el-dialog
      v-model="proposalOpen"
      title="提出交易约定"
      width="min(640px,94vw)"
      :close-on-click-modal="false"
      ><p class="muted">填写完整内容，地址和联系说明仅交易双方可见。</p>
      <el-form label-position="top" @submit.prevent="submitProposal"
        ><el-form-item label="交接方式"
          ><el-select v-model="form.tradeMethod" @change="methodChanged"
            ><el-option
              label="线下交接"
              :disabled="constraint === 'MAIL'"
              value="IN_PERSON" /><el-option
              label="自行邮寄"
              :disabled="constraint === 'MEET'"
              value="MAIL" /></el-select></el-form-item
        ><el-form-item
          :label="
            form.tradeMethod === 'IN_PERSON'
              ? '交接开始时间'
              : '约定邮寄时间（可选）'
          "
          ><el-date-picker
            v-model="form.handoverAt"
            type="datetime"
            placeholder="按你当前时区选择时间" /></el-form-item
        ><el-form-item
          v-if="form.tradeMethod === 'IN_PERSON'"
          label="交接结束时间"
          required
          ><el-date-picker
            v-model="form.handoverEndAt"
            type="datetime"
            placeholder="选择交接结束时间" /></el-form-item
        ><el-form-item
          v-if="form.tradeMethod === 'IN_PERSON'"
          label="公共交接点"
        >
          <el-select
            clearable
            v-model="form.spotId"
            placeholder="先选时间，推荐开放时段内的公共点"
            @change="
              form.handoverLocation =
                spots.find((s) => String(s.id) === form.spotId)?.location || ''
            "
          >
            <el-option
              v-for="s in spots.filter((s) =>
                fits(s, form.handoverAt, form.handoverEndAt),
              )"
              :key="s.id"
              :value="String(s.id)"
              :label="
                s.community +
                ' · ' +
                s.name +
                ' · ' +
                s.location +
                ' · ' +
                s.accessibility
              "
            /> </el-select
          >公共点按北京时间开放，双方均可使用。 </el-form-item
        ><el-form-item
          v-if="form.tradeMethod === 'IN_PERSON'"
          label="交接地点"
          required
          ><el-input
            v-model="form.handoverLocation"
            :readonly="!!form.spotId"
            maxlength="255" /></el-form-item
        ><el-form-item v-else label="邮寄地址" required
          ><el-input
            v-model="form.shippingAddress"
            type="textarea"
            :rows="2"
            maxlength="500" /></el-form-item
        ><el-form-item label="联系说明"
          ><el-input v-model="form.contactNote" maxlength="255" /></el-form-item
        ><el-form-item label="重要事项"
          ><el-input
            v-model="form.importantTerms"
            type="textarea"
            :rows="3"
            maxlength="10000" /></el-form-item
        ><el-form-item label="普通备注"
          ><el-input
            v-model="form.notes"
            type="textarea"
            :rows="2"
            maxlength="10000"
        /></el-form-item>
        <div class="form-actions">
          <el-button @click="proposalOpen = false">取消</el-button
          ><el-button type="primary" native-type="submit" :loading="busy"
            >保存约定</el-button
          >
        </div></el-form
      ></el-dialog
    >
  </div>
</template>
