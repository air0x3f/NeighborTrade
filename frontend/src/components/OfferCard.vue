<script setup lang="ts">
import { computed } from "vue";
import { auth } from "../core/auth";
import type { Msg } from "../core/chat";
import {
  type Deal,
  terms,
  picture,
  useTrading,
  remaining,
  yuan,
} from "../core/trading";
import DealActions from "./DealActions.vue";
import SecureImage from "./SecureImage.vue";
const props = defineProps<{ m: Msg; peer: string }>();
const me = auth.user!.id,
  now = useTrading();
const d = computed<Deal>(() => {
  const m = props.m,
    author = String(m.offerAuthor),
    other = author === me ? props.peer : me,
    odd = !!(m.dealTurn! % 2);
  return {
    id: m.dealId!,
    buyer: odd ? author : other,
    seller: odd ? other : author,
    buyerName: "买家",
    sellerName: "卖家",
    productId: m.productId!,
    title:
      m.offerTitle! +
      (Number(m.offerItems) > 1 ? " 等 " + m.offerItems + " 件" : ""),
    original: m.offerOriginal!,
    latest: m.offerAmount!,
    turn: m.dealTurn!,
    recipient: other,
    state: m.offerState === "PENDING" ? "ACTIVE" : m.offerState!,
    revision: m.dealRevision!,
    trade_id: m.dealTrade,
    actionable: m.offerState === "PENDING",
    created: m.sent,
    changed: m.sent,
    expires: m.offerExpires!,
  };
});
</script>
<template>
  <section class="deal-card im-offer" :class="{ quiet: !d.actionable }">
    <div class="deal-bar">
      <span class="deal-tag"
        >{{ String(m.offerAuthor) === me ? "我的" : "对方" }}正式{{
          d.turn % 2 ? "报价" : "还价"
        }}
        · 第 {{ d.turn }} 轮</span
      >{{ terms[m.offerState!] }}
    </div>
    <div class="deal-actions">
      <SecureImage
        v-if="m.coverId && m.productId"
        class="deal-photo"
        :src="picture(m.productId, m.coverId)!"
      /><strong>{{ d.title }}</strong>
    </div>
    <div class="deal-bar">
      <span class="deal-amount">{{ yuan(d.latest) }}</span><span
        class="deal-caption"
        >标价 {{ yuan(d.original) }}</span
      >
    </div>
    <p v-if="m.offerNote" class="deal-note">{{ m.offerNote }}</p>
    <p v-if="d.actionable" class="deal-caption">
      剩余 {{ remaining(d.expires, now) }} · 接受后进入正式交易
    </p>
    <DealActions :d="d" :now="now" short />
  </section>
</template>
