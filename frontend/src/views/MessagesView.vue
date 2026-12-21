<script setup lang="ts">
import ChatNav from "../components/ChatNav.vue";
import { useRoute } from "vue-router";
const group = useRoute().query.group;
import PersonLink from "../components/PersonLink.vue";
import { noticeProduct } from "../core/engagement";
import { readPage } from "../core/notices";
import { ref, onMounted } from "vue";
import { useRouter } from "vue-router";
import { api, query } from "../core/api";
import { date, errorText } from "../core/display";
import type { Notice, Page } from "../core/models";
const router = useRouter(),
  items = ref<Notice[]>([]),
  page = ref(1),
  total = ref(0),
  loading = ref(false),
  error = ref(""),
  busy = ref("");
import { latestRequest } from "../core/latest";
const beginLoad = latestRequest();
async function load() {
  const current = beginLoad();
  loading.value = true;
  error.value = "";
  try {
    const r = await api<Page<Notice>>(
      "/api/my/notifications" +
        query({ page: page.value - 1, size: 15, status: "SENT", group }),
    );
    if (!current()) return;
    items.value = r.content;
    total.value = r.totalElements;
  } catch (e) {
    if (current()) error.value = errorText(e);
  } finally {
    if (current()) loading.value = false;
  }
}
async function read(n: Notice) {
  if (n.readAt) return;
  await api("/api/my/notifications/" + n.id + "/read", "POST");
  n.readAt = new Date().toISOString();
  window.dispatchEvent(new Event("nt-notice-read"));
}
async function markPage() {
  if (busy.value || loading.value) return;
  busy.value = "page";
  error.value = "";
  try {
    await readPage(items.value);
  } catch (e) {
    error.value = "批量已读已暂停，已成功的操作会保留。" + errorText(e);
  } finally {
    busy.value = "";
    window.dispatchEvent(new Event("nt-notice-read"));
  }
}
async function open(n: Notice) {
  if (busy.value || loading.value) return;
  busy.value = n.id;
  try {
    await read(n);
    if (n.businessType === "NEGOTIATION" || n.businessType === "DEMAND") {
      await router.push(
        (n.businessType === "NEGOTIATION" ? "/negotiations/" : "/demands/") +
          n.businessId,
      );
      return;
    }
    if (n.notificationType === "CHAT_REPORT_RESULT") {
      await router.push("/chat?tab=reports");
      return;
    }
    const routes: Record<string, string> = {
      DISPUTE_CASE: "cases",
      APPEAL: "appeals",
      PUNISHMENT: "punishments",
      REEXAMINATION: "reexaminations",
      ACCOUNT_ASSOCIATION_CASE: "association-cases",
      ACCOUNT_ASSOCIATION_APPEAL: "association-appeals",
      ACCOUNT_ASSOCIATION_REEXAMINATION: "association-reexaminations",
    };
    const product = noticeProduct(n);
    if (n.notificationType === "FOLLOWED_PRODUCT")
      await router.push("/products/" + n.businessId);
    else if (n.notificationType === "NEW_FOLLOWER")
      await router.push("/social?tab=fans");
    else if (n.notificationType === "AVATAR_RESULT")
      await router.push("/account");
    else if (n.notificationType.startsWith("REVIEW_"))
      await router.push("/reviews?tab=ALL");
    else if (product) {
      await router.push(product);
    } else if (n.notificationType === "WAITLIST_OFFERED") {
      await router.push("/trade-coordination");
    } else if (n.businessType === "REEXAMINATION") {
      const kind = await api<string>(
        "/api/reexaminations/" + n.businessId + "/kind",
      );
      await router.push(
        "/governance/" +
          (kind === "ACCOUNT_ASSOCIATION_REEXAMINATION"
            ? "association-reexaminations"
            : "reexaminations") +
          "/" +
          n.businessId,
      );
    } else if (n.notificationType === "SWAP_MATCH")
      await router.push("/exchanges");
    else if (n.businessType === "EXCHANGE")
      await router.push("/exchanges/" + n.businessId);
    else if (routes[n.businessType])
      await router.push(
        "/governance/" + routes[n.businessType] + "/" + n.businessId,
      );
    else if (n.businessType === "CASE_DECISION")
      await router.push("/governance");
    else if (n.businessType === "RESERVATION")
      await router.push("/trades/" + n.businessId);
    else if (n.businessType === "CANCELLATION_REQUEST") {
      const r = await api<{ reservationId: string }>(
        "/api/cancellation-requests/" + n.businessId,
      );
      await router.push("/trades/" + r.reservationId);
    } else if (n.businessType === "TRADE_ARRANGEMENT") {
      const r = await api<{ reservationId: string }>(
        "/api/trade-arrangements/" + n.businessId,
      );
      await router.push("/trades/" + r.reservationId);
    } else if (n.businessType === "REVIEW") await router.push("/reviews");
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = "";
  }
}
onMounted(load);
</script>
<template>
  <ChatNav />
  <div class="page-heading">
    <span class="eyebrow">消息与进展</span>
    <h1>消息中心</h1>
    <RouterLink to="/exchanges">换物推荐和订阅</RouterLink>
    <p>查看已送达的站内通知，及时处理交易进展。</p>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <section v-loading="loading" class="panel">
    <div class="button-row">
      <el-button :disabled="!!busy || loading" @click="load"
        >刷新消息</el-button
      >
      <el-button
        :loading="busy === 'page'"
        :disabled="!!busy || loading || !items.some((n) => !n.readAt)"
        @click="markPage"
      >
        本页全部标为已读
      </el-button>
    </div>
    <div
      v-for="n in items"
      :key="n.id"
      class="notice-row"
      :class="{ unread: !n.readAt }"
    >
      <span class="notice-dot"></span>
      <div class="grow">
        <h3>
          <el-tag v-if="noticeProduct(n)" type="success">降价提醒</el-tag>
          <el-tag v-else>{{
            n.notificationType.startsWith("REVIEW_")
              ? "评价"
              : n.businessType === "USER"
                ? "互动"
                : n.businessType === "SYSTEM"
                  ? "系统"
                  : [
                        "RESERVATION",
                        "TRADE_ARRANGEMENT",
                        "CANCELLATION_REQUEST",
                        "EXCHANGE",
                      ].includes(n.businessType)
                    ? "交易"
                    : "平台处理"
          }}</el-tag>
          {{ n.title }}
        </h3>
        <PersonLink
          v-if="n.notificationType === 'NEW_FOLLOWER' && n.businessId"
          :id="n.businessId"
        />
        <p class="prose">{{ n.content }}</p>
        <small class="muted"
          >{{ date(n.sentAt) }} · {{ n.readAt ? "已读" : "未读" }}</small
        >
      </div>
      <el-button
        :disabled="!!busy || loading"
        :loading="busy === n.id"
        @click="open(n)"
        >{{ n.readAt ? "查看" : "阅读消息" }}</el-button
      >
    </div>
    <el-empty v-if="!loading && !items.length" description="暂无已送达的消息" />
  </section>
  <el-pagination
    prev-text="上一页"
    next-text="下一页"
    v-if="total > 15"
    v-model:current-page="page"
    :total="total"
    :page-size="15"
    :disabled="!!busy"
    layout="prev,pager,next,total"
    @current-change="load"
  />
</template>
