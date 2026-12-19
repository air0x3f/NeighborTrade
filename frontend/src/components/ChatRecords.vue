<script setup lang="ts">
import { ref } from "vue";
import { api, query, parseResponse } from "../core/api";
import { base, chatError, moment, messageLabel, type Msg } from "../core/chat";
import ChatImage from "./ChatImage.vue";
const props = defineProps<{ evidence?: string; report?: string }>();
type Data = {
  records: { id: string; snapshot: string; digest: string }[];
  report?: { reason: string; decision?: string };
  audit?: { actorId: string; purpose: string; created: string }[];
};
const data = ref<Data>(),
  error = ref(""),
  open = ref(false);
const parse = (x: string) => parseResponse(x) as Msg;
async function show() {
  open.value = true;
  error.value = "";
  data.value = undefined;
  try {
    data.value = await api<Data>(base + "/records" + query({ ...props }));
  } catch (e) {
    error.value = chatError(e);
  }
}
</script>
<template>
  <el-button @click="show">核验聊天材料</el-button
  ><el-dialog
    v-model="open"
    destroy-on-close
    append-to-body
    title="平台记录核验"
    width="min(620px,94vw)"
  >
    <el-alert v-if="error" type="warning" :title="error" />
    <template v-if="data"
      ><p>本次查看已记录。平台可核对消息来源，现实情况仍需独立判断。</p>
      <p v-if="data.report">
        {{ data.report.reason }} {{ data.report.decision }}
      </p>
      <article class="im-proof" v-for="r in data.records" :key="r.id">
        <small
          >消息 {{ parse(r.snapshot).id }} · 发送人
          {{ parse(r.snapshot).authorId || "平台" }} ·
          {{ moment(parse(r.snapshot).sent) }}</small
        >
        <p>
          {{ messageLabel(parse(r.snapshot).kind, parse(r.snapshot).body) }}
        </p>
        <p v-if="parse(r.snapshot).card">{{ parse(r.snapshot).card }}</p>
        <small
          >交易 {{ parse(r.snapshot).tradeId || "—" }} · 商品
          {{ parse(r.snapshot).productId || "—" }}</small
        >
        <ChatImage
          v-if="parse(r.snapshot).kind === 'IMAGE'"
          :id="r.id"
          record
        />
        <details>
          <summary>记录与完整性摘要</summary>
          {{ r.snapshot }}
          <p>SHA-256 {{ r.digest }}</p>
        </details>
      </article>
      <details v-if="data.audit">
        <summary>查阅与处理记录</summary>
        <p v-for="(e, i) in data.audit" :key="i">
          {{ e.actorId }} · {{ e.purpose }} · {{ moment(e.created) }}
        </p>
      </details>
    </template></el-dialog
  >
</template>
