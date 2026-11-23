<script setup lang="ts">
import { ref, onMounted } from "vue";
import { useRoute } from "vue-router";
import { api, query } from "../core/api";
import { date, errorText } from "../core/display";
import type { Page } from "../core/models";
import StateTag from "../components/StateTag.vue";
interface Case {
  id: string;
  reservationId: string;
  productId: string;
  productTitle: string;
  buyerDisplayName: string;
  sellerDisplayName: string;
  requesterDisplayName: string;
  requestReason: string;
  deadlineAt: string | null;
  escalatedAt: string;
}
interface Notice {
  id: string;
  notificationType: string;
  deliveryStatus: string;
  sentAt: string | null;
  latestAttemptNo: number | null;
  latestErrorCode: string | null;
}
interface Task {
  id: string;
  notificationId: string;
  status: string;
  attemptCount: number;
  maxAttempts: number;
  idempotencyKey: string;
}
interface Detail {
  request: Case;
  notices: Notice[];
  tasks: Task[];
}
const route = useRoute(),
  items = ref<Case[]>([]),
  detail = ref<Detail | null>(null),
  page = ref(1),
  total = ref(0),
  loading = ref(false),
  error = ref("");
const noticeNames: Record<string, string> = {
  CANCELLATION_REQUESTED: "取消申请",
  CANCELLATION_REMINDER_24H: "24小时提醒",
  CANCELLATION_REMINDER_40H: "40小时提醒",
  CANCELLATION_ESCALATED: "逾期升级",
};
function meaning(n: Notice) {
  if (n.deliveryStatus === "SENT") return "已成功送达";
  if (n.deliveryStatus === "PENDING") return "等待任务处理";
  return n.latestErrorCode?.startsWith("SUPPRESSED_")
    ? "受控抑制，已停止发送"
    : "未送达终态，需要核查任务与历史";
}
async function load() {
  loading.value = true;
  error.value = "";
  try {
    if (route.params.id)
      detail.value = await api(
        "/api/admin/cancellation-reviews/" + route.params.id,
      );
    else {
      const result = await api<Page<Case>>(
        "/api/admin/cancellation-reviews" +
          query({ page: page.value - 1, size: 15 }),
      );
      items.value = result.content;
      total.value = result.totalElements;
    }
  } catch (e) {
    error.value = errorText(e);
  } finally {
    loading.value = false;
  }
}
onMounted(load);
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">平台治理</span>
    <h1>取消审查队列</h1>
    <p>查看超过响应期限、已转入平台审查的取消申请。</p>
  </div>
  <el-alert
    title="本页为只读监控。转入审查不会自动同意取消或释放商品；正式裁决流程尚未开放。"
    type="warning"
    :closable="false"
  /><el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div v-loading="loading">
    <template v-if="detail"
      ><RouterLink to="/platform/review" class="back-link"
        >返回审查队列</RouterLink
      >
      <section class="panel">
        <h2>{{ detail.request.productTitle }}</h2>
        <p>
          {{ detail.request.buyerDisplayName }} 与
          {{ detail.request.sellerDisplayName }}
        </p>
        <dl class="detail-facts">
          <dt>申请方</dt>
          <dd>{{ detail.request.requesterDisplayName }}</dd>
          <dt>申请原因</dt>
          <dd class="prose">{{ detail.request.requestReason }}</dd>
          <dt>响应期限</dt>
          <dd>{{ date(detail.request.deadlineAt) }}</dd>
          <dt>升级时间</dt>
          <dd>{{ date(detail.request.escalatedAt) }}</dd>
        </dl>
        <StateTag value="PLATFORM_REVIEW" />
        <p class="small-note section-gap">
          商品继续被该预约占用。此页面不展示交接地址与联系说明。
        </p>
      </section>
      <section class="panel section-gap">
        <h2>关联通知</h2>
        <article v-for="n in detail.notices" :key="n.id" class="history-item">
          <div class="row-between">
            <h3>{{ noticeNames[n.notificationType] || n.notificationType }}</h3>
            <StateTag :value="n.deliveryStatus" />
          </div>
          <p>{{ meaning(n) }} · {{ date(n.sentAt) }}</p>
          <small class="muted"
            >最近尝试：{{ n.latestAttemptNo ?? "无记录" }} · 错误类别：{{
              n.latestErrorCode || "无"
            }}</small
          >
          <p class="small-note">通知编号 {{ n.id }}</p>
        </article>
        <el-empty
          v-if="!detail.notices.length"
          description="未发现关联通知，请核查历史数据"
        />
      </section>
      <section class="panel section-gap">
        <h2>全部关联发送任务</h2>
        <p class="small-note">
          同一通知若存在多个任务，会逐一列出；不会将 DEAD 误认为业务已取消。
        </p>
        <article v-for="t in detail.tasks" :key="t.id" class="history-item">
          <div class="row-between">
            <strong class="prose">任务 {{ t.id }}</strong
            ><StateTag :value="t.status" />
          </div>
          <p>
            已领取 {{ t.attemptCount }} / {{ t.maxAttempts }} 次 · 通知
            {{ t.notificationId }}
          </p>
          <p
            v-if="t.idempotencyKey !== 'send-notification:' + t.notificationId"
            class="small-note"
          >
            发现非标准任务幂等键，需核查关联。
          </p>
        </article>
        <el-empty
          v-if="!detail.tasks.length"
          description="未发现关联发送任务"
        /></section
    ></template>
    <section v-else-if="!route.params.id" class="panel">
      <article v-for="c in items" :key="c.id" class="audit-row">
        <div class="grow">
          <h3>{{ c.productTitle }}</h3>
          <p>
            {{ c.requesterDisplayName }} 发起 · {{ date(c.escalatedAt) }} 升级
          </p>
          <p class="prose">{{ c.requestReason }}</p>
        </div>
        <RouterLink :to="'/platform/review/' + c.id" class="button-link small"
          >查看审查信息</RouterLink
        >
      </article>
      <el-empty
        v-if="!loading && !items.length"
        description="暂无待平台审查的取消申请"
      />
    </section>
  </div>
  <el-pagination
    v-if="!route.params.id && total > 15"
    v-model:current-page="page"
    :total="total"
    :page-size="15"
    prev-text="上一页"
    next-text="下一页"
    layout="prev,pager,next,total"
    @current-change="load"
  />
</template>
