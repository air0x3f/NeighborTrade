<script setup lang="ts">
import { ref, onMounted } from "vue";
import { useRoute } from "vue-router";
import { ElMessageBox, ElMessage } from "element-plus";
import { api, query } from "../core/api";
import { useClock } from "../core/clock";
import {
  remaining,
  progress,
  reviewTabs,
  intents,
  type Trade,
} from "../core/community";
import { date, errorText } from "../core/display";
import type { Page } from "../core/models";
import ReviewComposer from "./ReviewComposer.vue";
import PersonLink from "./PersonLink.vue";
import ReviewCard from "./ReviewCard.vue";
const now = useClock();
const props = defineProps<{ reservation?: string }>();
const initial = String(useRoute().query.tab || "");
const tab = ref(
    props.reservation
      ? "ALL"
      : Object.keys(reviewTabs).includes(initial)
        ? initial
        : "PENDING",
  ),
  data = ref<Page<Trade>>(),
  page = ref(1),
  busy = ref(false),
  error = ref(""),
  posting = ref(false);
let seq = 0;
async function load(reset = false) {
  const key = ++seq;
  if (reset) page.value = 1;
  busy.value = true;
  error.value = "";
  try {
    const result = await api<Page<Trade>>(
      "/api/my/review-center" +
        query({
          reservationId: props.reservation,
          page: page.value - 1,
          size: 6,
          tab: tab.value,
        }),
    );
    if (key === seq) {
      data.value = result;
      if (!result.content.length && page.value > 1) await load(true);
    }
  } catch (e) {
    if (key === seq) error.value = errorText(e);
  } finally {
    if (key === seq) busy.value = false;
  }
}
async function discuss(id: string, reply: boolean) {
  if (posting.value) return;
  posting.value = true;
  try {
    const entry = await ElMessageBox.prompt(
      "内容沿用原评价公开范围，只能提交一次，请勿包含私人信息。",
      reply ? "回复评价" : "追加评价",
      {
        inputType: "textarea",
        inputValidator: (s: string) =>
          (!!s?.trim() && s.length <= 500) || "请输入 1 至 500 字",
      },
    ).catch(() => null);
    if (!entry) return;
    await api("/api/reviews/" + id + (reply ? "/reply" : "/addendum"), "POST", {
      text: entry.value,
    });
    ElMessage.success("提交成功");
    await load();
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    posting.value = false;
  }
}
onMounted(() => load());
</script>
<template>
  <div class="nt-stack">
    <div>
      <el-button :loading="busy" @click="load()">刷新评价进度</el-button>
    </div>
    <el-tabs v-if="!reservation" v-model="tab" @tab-change="load(true)"
      ><el-tab-pane
        v-for="(label, key) in reviewTabs"
        :label="label"
        :name="key"
        :key="key"
    /></el-tabs>
    <div v-if="error">
      {{ error }} <el-button @click="load()">重试</el-button>
    </div>
    <el-skeleton v-else-if="busy" animated />
    <template v-else-if="data"
      ><el-empty
        v-if="!data.content.length"
        :description="reservation ? '请在主交易中评价' : '暂无相关交易'"
      />
      <section
        v-for="row in data.content"
        :key="row.reservationId"
        :class="{ panel: !reservation }"
        class="nt-stack"
      >
        <div class="nt-line">
          <PersonLink :id="row.partnerId" /><RouterLink
            :to="'/trades/' + row.reservationId"
            >{{ intents[row.tradeType] }} · {{ row.title }}</RouterLink
          ><el-tag>{{ progress(row) }}</el-tag>
        </div>
        <small v-if="row.dueAt"
          >评价截止 {{ date(row.dueAt) }}
          <span v-if="row.unlockedAt"> · 解锁于 {{ date(row.unlockedAt) }}</span
          ><span v-else> · {{ remaining(row.dueAt, now) }}</span></small
        >
        <template v-for="k in ['sent', 'received'] as const" :key="k"
          ><div v-if="row[k]">
            <strong>{{ k === "sent" ? "我的评价" : "收到的评价" }}</strong> ·
            {{
              row[k]?.hidden
                ? "正文已隐藏"
                : row[k]?.publicBody
                  ? row[k]?.anonymous
                    ? "匿名公开"
                    : "署名公开"
                  : "仅双方可见"
            }}
            <ReviewCard v-if="row[k]?.detail" :detail="row[k]!.detail!" />
            <el-button
              v-if="row[k]?.canReply || row[k]?.canAdd"
              :disabled="posting"
              @click="discuss(row[k]!.id, k === 'received')"
              >{{ k === "sent" ? "追加评价" : "回复评价" }}</el-button
            >
          </div></template
        >
        <ReviewComposer v-if="row.canWrite" :row="row" @changed="load()" />
      </section>
      <el-pagination
        v-if="data.totalPages > 1"
        layout="prev,pager,next"
        :pager-count="5"
        :total="data.totalElements"
        :page-size="6"
        v-model:current-page="page"
        @current-change="load()"
      />
    </template>
  </div>
</template>
