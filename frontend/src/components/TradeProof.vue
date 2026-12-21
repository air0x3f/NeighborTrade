<script setup lang="ts">
import { ref, onMounted, computed } from "vue";
import { api, privateDocument } from "../core/api";
import { terms, yuan, format, cents, stamp } from "../core/trading";
import { errorText } from "../core/display";
import SecureImage from "./SecureImage.vue";
import { deliveryLabel } from "../core/delivery";
const emit = defineEmits<{ constraint: [mode?: string] }>();
interface Proof {
  deliveryMode?: string;
  deliveryUnknown: boolean;
  id: string;
  status: string;
  type: string;
  buyer: string;
  seller: string;
  source: string;
  created: string;
  generated: string;
  version: string;
  deal?: string;
  original: number;
  amount: number;
  lines: {
    reservation: string;
    image?: string;
    title: string;
    intent: string;
    price: number;
    agreed: number;
  }[];
  events: { at: string; label: string }[];
  agreements: {
    version_no: number;
    trade_method: string;
    status: string;
    handover_at: string;
    confirmed_at?: string;
  }[];
}
const props = defineProps<{ id: string; full?: boolean; status?: string }>();
const value = ref<Proof>(),
  error = ref(""),
  busy = ref(false);
const saving = computed(() =>
  format(
    (cents(value.value?.original) ?? 0n) - (cents(value.value?.amount) ?? 0n),
  ),
);
onMounted(async () => {
  try {
    value.value = await api<Proof>("/api/trading/" + props.id);
    emit("constraint", value.value.deliveryMode);
  } catch (e) {
    error.value = errorText(e);
  }
});
async function download() {
  busy.value = true;
  try {
    const url = URL.createObjectURL(await privateDocument("receipt", props.id)),
      a = document.createElement("a");
    a.href = url;
    a.download = "邻里易物-交易确认-" + props.id + ".pdf";
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 30000);
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
function printPage() {
  window.print();
}
</script>
<template>
  <section class="deal-box" :id="full ? 'confirmation' : undefined">
    <p v-if="error" class="deal-error">{{ error }}</p>
    <template v-if="value">
      <div class="deal-bar">
        <h2>
          {{ full ? "邻里易物 · 交易确认凭证" : value.type + " · 金额明细" }}
        </h2>
        <span class="deal-tag">{{ terms[value.status] || value.status }}</span>
      </div>
      <p>
        交付限制 ·
        {{
          deliveryLabel(value.deliveryMode, value.deliveryUnknown)
        }}。地点和费用以双方确认的约定为准。
      </p>
      <p v-if="full">
        主预约 {{ value.id }} · {{ value.type }} · {{ stamp(value.created)
        }}<br />买方 {{ value.buyer }}　卖方 {{ value.seller }}
      </p>
      <div class="deal-band" v-if="value.lines.length">
        <div class="deal-bar">
          <strong>{{ value.source }}</strong><span class="deal-amount">{{
            yuan(value.amount)
          }}</span>
        </div>
        <div class="deal-caption">
          原标价 {{ yuan(value.original) }} · 优惠 ¥{{ saving }} ·
          {{
            ["一换一", "多件换物"].includes(value.type)
              ? "仅作交换参考"
              : value.status === "PENDING"
                ? "等待卖家确认"
                : "平台不代收款"
          }}
        </div>
      </div>
      <p v-else>暂无可核验的历史金额</p>
      <div class="deal-bar" v-for="l in value.lines" :key="l.reservation">
        <div class="deal-actions">
          <SecureImage
            v-if="full && l.image"
            private
            class="deal-photo"
            :alt="l.title"
            :src="
              '/api/reservations/' +
              l.reservation +
              '/snapshot-images/' +
              l.image +
              '/content'
            "
          /><strong>{{ l.title }}</strong>
        </div>
        <span
          >{{ l.intent === "GIFT" ? "赠送" : yuan(l.agreed) }}
          <del v-if="l.agreed !== l.price">{{ yuan(l.price) }}</del></span
        >
      </div>
      <div class="deal-actions">
        <RouterLink v-if="!full" :to="'/confirmation/' + value.id"
          >交易时间轴与确认凭证</RouterLink
        >
        <el-button v-if="full" @click="printPage">打印</el-button>
        <el-button @click="download" :loading="busy">下载 PDF</el-button>
      </div>
      <template v-if="full">
        <h3>交接约定</h3>
        <p v-if="!value.agreements.length">暂未制定</p>
        <p v-for="a in value.agreements" :key="a.version_no">
          第 {{ a.version_no }} 版 ·
          {{
            a.trade_method === "IN_PERSON"
              ? "面交"
              : a.trade_method === "MAIL"
                ? "邮寄"
                : a.trade_method
          }}
          · {{ stamp(a.handover_at) }} ·
          {{ a.confirmed_at ? "已确认" : "未确认" }}
        </p>
        <h3>交易时间轴</h3>
        <div class="deal-guide">
          <div class="deal-step" v-for="(e, i) in value.events" :key="i">
            <div class="deal-caption">{{ stamp(e.at) }}</div>
            {{ e.label }}
          </div>
        </div>
        <p class="deal-caption">
          生成于 {{ stamp(value.generated) }} · 记录版本 {{ value.version
          }}<br />本记录用于核对平台内的交易约定，不是发票、支付证明或履约担保。状态以平台最新记录为准。
        </p>
      </template></template
    ><el-skeleton v-else-if="!error" animated :rows="2" />
  </section>
</template>
