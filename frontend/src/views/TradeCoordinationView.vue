<script setup lang="ts">
import { ref, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { useClock } from "../core/clock";
import { offerTimer } from "../core/waitlist";
import { handoverCalendar } from "../core/calendar";
import { api } from "../core/api";
import { date, errorText } from "../core/display";
import type { ReservationDetail } from "../core/models";

type Entry = {
  id: string;
  productId: string;
  title: string;
  status: string;
  joinedAt: string;
  offeredUntil: string | null;
  reservationId: string | null;
};
type Slot = {
  id: string;
  reservationId: string;
  title: string;
  handoverAt: string;
  handoverEndAt: string;
  handoverLocation: string;
};
const now = useClock();
const route = useRoute();
const router = useRouter();
const tab = ref(route.query.tab === "schedule" ? "schedule" : "waitlist");
const entries = ref<Entry[]>([]);
const slots = ref<Slot[]>([]);
const page = ref(0);
const loading = ref(false);
const busy = ref(false);
const error = ref("");
const labels: Record<string, string> = {
  WAITING: "排队中",
  OFFERED: "请确认",
  CLAIMED: "已转为预约",
  WITHDRAWN: "已退出",
  CLOSED: "已结束",
  EXPIRED: "确认已过期",
};

async function load(nextPage = page.value) {
  if (loading.value) return;
  loading.value = true;
  error.value = "";
  try {
    [entries.value, slots.value] = await Promise.all([
      api<Entry[]>("/api/my/waitlist?page=" + nextPage),
      api<Slot[]>("/api/my/handover-schedule"),
    ]);
    page.value = nextPage;
  } catch (e) {
    error.value = errorText(e);
  } finally {
    loading.value = false;
  }
}

async function action(entry: Entry, claim: boolean) {
  if (busy.value || loading.value) return;
  busy.value = true;
  try {
    if (claim) {
      await ElMessageBox.confirm(
        "确认后会创建正式预约并等待卖家响应。",
        "确认预约",
        {
          confirmButtonText: "创建预约",
          cancelButtonText: "暂不确认",
        },
      );
      if (!offerTimer(entry.offeredUntil, Date.now()).open) {
        ElMessage.warning("请刷新核对候补期限");
        await load();
        return;
      }
      const result = await api<ReservationDetail>(
        "/api/my/waitlist/" + entry.id + "/claim",
        "POST",
      );
      ElMessage.success("已转为预约，等待卖家处理");
      await router.push("/trades/" + result.summary.id);
    } else {
      await ElMessageBox.confirm(
        "退出后将失去这次排队或确认机会。",
        "退出候补",
      );
      await api("/api/my/waitlist/" + entry.id + "/withdraw", "POST");
      await load();
    }
  } catch (e) {
    if (e !== "cancel" && e !== "close") {
      ElMessage.error(errorText(e));
      await load();
    }
  } finally {
    busy.value = false;
  }
}
function exportCalendar(slot: Slot) {
  try {
    const file = new Blob([handoverCalendar(slot)], {
      type: "text/calendar;charset=utf-8",
    });
    const url = URL.createObjectURL(file);
    const link = document.createElement("a");
    link.download = "NeighborTrade.ics";
    link.href = url;
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  } catch (e) {
    ElMessage.error(errorText(e));
  }
}
onMounted(() => load());
</script>

<template>
  <div class="page-heading">
    <h1>候补与交接</h1>
    <p>查看商品候补机会和已确认的线下交接时段。</p>
  </div>
  <section class="panel" v-loading="loading">
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-button :disabled="loading || busy" @click="load()">刷新</el-button>
    <el-tabs v-model="tab">
      <el-tab-pane label="我的候补" name="waitlist">
        <article v-for="entry in entries" :key="entry.id" class="notice-row">
          <div class="grow">
            <RouterLink :to="'/products/' + entry.productId">{{
              entry.title
            }}</RouterLink>
            <p>
              {{ labels[entry.status] || entry.status }} ·
              {{ date(entry.joinedAt) }}
            </p>
            <p v-if="entry.status === 'OFFERED' && entry.offeredUntil">
              确认截止 {{ date(entry.offeredUntil) }} ·
              {{ offerTimer(entry.offeredUntil, now).text }}
            </p>
          </div>
          <el-button
            v-if="entry.status === 'OFFERED'"
            type="primary"
            :disabled="busy || !offerTimer(entry.offeredUntil, now).open"
            @click="action(entry, true)"
            >确认预约</el-button
          >
          <el-button
            v-if="['WAITING', 'OFFERED'].includes(entry.status)"
            :disabled="busy"
            @click="action(entry, false)"
            >退出候补</el-button
          >
          <RouterLink
            v-if="entry.reservationId"
            :to="'/trades/' + entry.reservationId"
            >查看预约</RouterLink
          >
        </article>
        <el-empty
          v-if="!loading && !entries.length"
          description="本页暂无候补记录"
        />
        <el-button v-if="page > 0" :disabled="loading" @click="load(page - 1)"
          >上一页</el-button
        >
        <el-button
          v-if="entries.length === 20"
          :disabled="loading"
          @click="load(page + 1)"
          >下一页</el-button
        >
      </el-tab-pane>
      <el-tab-pane label="我的交接日程" name="schedule">
        <p v-if="slots.length" class="muted">
          日历文件包含时段及提前 15
          分钟提醒，省略商品名和地址。改期后请自行更新日历。
        </p>
        <article v-for="slot in slots" :key="slot.id" class="notice-row">
          <div class="grow">
            <RouterLink :to="'/trades/' + slot.reservationId">{{
              slot.title
            }}</RouterLink>
            <p>{{ date(slot.handoverAt) }} 至 {{ date(slot.handoverEndAt) }}</p>
            <p>{{ slot.handoverLocation }}</p>
          </div>
          <el-button @click="exportCalendar(slot)">下载日历</el-button>
        </article>
        <el-empty
          v-if="!loading && !slots.length"
          description="暂无即将进行的线下交接"
        />
      </el-tab-pane>
    </el-tabs>
  </section>
</template>
