<script setup lang="ts">
import { ref } from "vue";
import { api, query } from "../core/api";
import { base, type Msg, moment, messageLabel, chatError } from "../core/chat";
import { ElMessage, ElMessageBox } from "element-plus";
import ChatImage from "./ChatImage.vue";
const props = defineProps<{ id: string }>(),
  emit = defineEmits(["done"]);
const open = ref(false),
  busy = ref(false),
  items = ref<Msg[]>([]),
  peer = ref(""),
  selected = ref<Msg[]>([]),
  q = ref(""),
  day = ref(""),
  reason = ref(""),
  error = ref(""),
  more = ref(false);
async function load(older = false) {
  if (busy.value) return;
  busy.value = true;
  open.value = true;
  error.value = "";
  try {
    const data = await api<{ peerId: string; items: Msg[] }>(
      base +
        "/cases/" +
        props.id +
        query({
          q: q.value,
          day: day.value,
          before: older ? items.value.at(-1)?.seq : undefined,
        }),
    );
    peer.value = data.peerId;
    items.value = older ? [...items.value, ...data.items] : data.items;
    more.value = data.items.length === 40;
  } catch (e) {
    error.value =
      e instanceof Error && e.message.includes("状态")
        ? "仅在本人举证窗口内可以提交聊天证据"
        : chatError(e);
  } finally {
    busy.value = false;
  }
}
function toggle(m: Msg) {
  const i = selected.value.findIndex((x) => x.id === m.id);
  if (i >= 0) selected.value.splice(i, 1);
  else if (selected.value.length < 20) selected.value.push(m);
}
async function submit() {
  if (
    !(await ElMessageBox.confirm(
      "仅披露下方选定记录及对应图片。提交后即使撤回普通消息，已提交材料仍保留。",
      "确认提交聊天证据",
    ).catch(() => false))
  )
    return;
  busy.value = true;
  try {
    await api(base + "/cases/" + props.id, "POST", {
      peer: peer.value,
      sequences: selected.value.map((m) => m.seq),
      reason: reason.value,
    });
    open.value = false;
    selected.value = [];
    reason.value = "";
    emit("done");
    ElMessage.success("已提交聊天证据");
  } catch (e) {
    error.value = chatError(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <el-button @click="load()">选择站内聊天记录</el-button>
  <el-dialog
    v-model="open"
    append-to-body
    destroy-on-close
    title="交易聊天举证"
    width="min(680px,96vw)"
  >
    <p>
      显示该交易及预约前关联同一商品的消息。仅选择必要内容，最多20条。记录将向案件双方和有处理权限的管理员披露。
    </p>
    <div class="im-line">
      <el-input v-model="q" placeholder="关键词" /><input
        type="date"
        v-model="day"
      /><el-button @click="load()">查找</el-button>
    </div>
    <div style="max-height: 36vh; overflow: auto">
      <div v-for="m in items" :key="m.id" class="im-proof">
        <el-checkbox
          :model-value="selected.some((x) => x.id === m.id)"
          @change="toggle(m)"
          >{{ m.authorId === peer ? "对方" : m.authorId ? "我" : "平台" }} ·
          {{ moment(m.sent) }} ·
          {{ m.tradeId ? "本笔交易" : "预约前商品咨询" }}</el-checkbox
        >
        <p>{{ messageLabel(m.kind, m.body) }} {{ m.card }}</p>
        <ChatImage v-if="m.kind === 'IMAGE'" :id="m.id" />
      </div>
      <el-button v-if="more" @click="load(true)">更早记录</el-button>
      <p v-if="!items.length && !busy">暂无可选记录</p>
    </div>
    <h3>披露预览 · {{ selected.length }} 条</h3>
    <div v-for="m in selected" :key="m.id" class="im-proof">
      {{ moment(m.sent) }} · {{ messageLabel(m.kind, m.body) }} {{ m.card
      }}<ChatImage v-if="m.kind === 'IMAGE'" :id="m.id" /><el-button
        text
        @click="toggle(m)"
        >移除</el-button
      >
    </div>
    <el-input
      v-model="reason"
      type="textarea"
      maxlength="800"
      placeholder="说明聊天记录与本案的关系"
    /><el-alert v-if="error" :title="error" type="warning" />
    <el-button
      type="primary"
      :loading="busy"
      :disabled="!selected.length || !reason.trim()"
      @click="submit"
      >提交选定证据</el-button
    >
  </el-dialog>
</template>
