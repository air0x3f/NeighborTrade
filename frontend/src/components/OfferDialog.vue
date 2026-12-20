<script setup lang="ts">
import { computed, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import {
  type Deal,
  type Part,
  cents,
  format,
  discount,
  validOffer,
  yuan,
} from "../core/trading";
import { api } from "../core/api";
import { errorText, conditions } from "../core/display";
import SecureImage from "./SecureImage.vue";
const props = defineProps<{
  parts?: Part[];
  deal?: Deal;
  reply?: string;
  seller?: string;
  quality?: string;
  label?: string;
}>();
const emit = defineEmits<{ done: [Deal] }>();
const router = useRouter();
const show = ref(false),
  busy = ref(false),
  error = ref(""),
  amount = ref(""),
  note = ref(""),
  minutes = ref(1440);
const original = computed(() =>
  props.deal
    ? cents(props.deal.original)!
    : (props.parts || []).reduce((sum, p) => sum + (cents(p.price) ?? 0n), 0n),
);
const valid = computed(() =>
  validOffer(cents(amount.value), original.value, props.deal),
);
let previous = "",
  request = "";
function open() {
  error.value = "";
  show.value = true;
}
defineExpose({ open });
async function submit() {
  if (busy.value || !valid.value) return;
  busy.value = true;
  error.value = "";
  const d = props.deal;
  const body = {
    products: props.parts?.map((p) => p.id),
    versions: props.parts?.map((p) => p.tradeVersion),
    replyId: props.reply,
    action: d ? "COUNTER" : "OPEN",
    turn: d?.turn || 0,
    revision: d?.revision || 0,
    amount: format(cents(amount.value)!),
    minutes: minutes.value,
    note: note.value,
  };
  if (previous !== JSON.stringify(body)) {
    request = crypto.randomUUID();
    previous = JSON.stringify(body);
  }
  try {
    const done = await api<Deal>(
      "/api/negotiations" + (d ? "/" + d.id : ""),
      "POST",
      { ...body, request },
    );
    show.value = false;
    previous = "";
    amount.value = "";
    note.value = "";
    emit("done", done);
    window.dispatchEvent(new Event("nt-chat"));
    if (!d) {
      ElMessage.success("已发送正式报价，可在聊天中查看");
      await router.push("/negotiations/" + done.id);
    }
  } catch (e) {
    error.value = errorText(e) + " 请核对最新金额、商品条件及可用状态。";
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <el-button type="primary" @click="open">{{
    label || (deal ? "还价" : "我要砍价")
  }}</el-button>
  <el-dialog
    append-to-body
    v-model="show"
    :title="deal ? '提交正式还价' : '给商品出个价'"
    width="min(480px,94vw)"
    :close-on-click-modal="false"
  >
    <form class="deal-form" @submit.prevent="submit">
      <div v-for="p in parts" :key="p.id" class="deal-actions">
        <SecureImage
          v-if="p.coverImageUrl"
          class="deal-photo"
          :src="p.coverImageUrl"
        />
        <div>
          <b>{{ p.title }}</b> · {{ yuan(p.price) }}
          <p class="deal-caption" v-if="seller">
            {{ seller }} · {{ conditions[quality || ""] }}
          </p>
        </div>
      </div>
      <div v-if="deal">
        <b>{{ deal.title }}</b> · 第 {{ deal.turn }} 轮对方报价
        {{ yuan(deal.latest) }}
      </div>
      <div class="deal-band">
        <label
          >我的{{ deal ? "还价" : "报价" }}（元）<el-input
            v-model="amount"
            placeholder="输入金额，最多两位小数"
            maxlength="13"
            inputmode="decimal"
            size="large"
        /></label>
        <div class="deal-actions" v-if="!deal">
          <el-button
            v-for="rate in [90, 85, 80]"
            :key="rate"
            @click="amount = discount(original, rate)"
            >{{
              rate === 85 ? "八五折" : rate === 90 ? "九折" : "八折"
            }}</el-button
          >
        </div>
        <p class="deal-caption">
          标价合计 ¥{{ format(original) }}
          <span v-if="valid">
            · 优惠 ¥{{ format(original - cents(amount)!) }}</span
          >
        </p>
        <p v-if="amount && !valid" class="deal-error">
          {{
            cents(amount) === original
              ? "同价请使用原价预约"
              : deal
                ? "还价须在上次要价和对方报价之间"
                : "请填写低于原价的正数，最多两位小数"
          }}
        </p>
      </div>
      <label
        >有效期<el-select v-model="minutes"
          ><el-option
            v-for="v in [30, 120, 360, 720, 1440, 2880]"
            :value="v"
            :label="v === 30 ? '30 分钟' : v / 60 + ' 小时'"
            :key="v" /></el-select
      ></label>
      <label
        >留言（可选）<el-input
          v-model="note"
          maxlength="240"
          type="textarea"
          show-word-limit
      /></label>
      <p class="deal-caption">
        报价期间商品仍可被其他用户预约。对方接受后直接建立正式交易。协商总时长上限
        7 天。
      </p>
      <p role="alert" class="deal-error" v-if="error">{{ error }}</p>
      <div class="deal-actions">
        <el-button @click="show = false">取消</el-button
        ><el-button
          native-type="submit"
          :disabled="!valid"
          :loading="busy"
          type="primary"
          >{{ deal ? "确认还价" : "确认出价" }}</el-button
        >
      </div>
    </form></el-dialog
  >
</template>
