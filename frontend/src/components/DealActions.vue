<script setup lang="ts">
import { computed, ref } from "vue";
import { ElMessageBox, ElMessage } from "element-plus";
import { api } from "../core/api";
import { errorText } from "../core/display";
import { auth } from "../core/auth";
import { type Deal, canAct, yuan } from "../core/trading";
import OfferDialog from "./OfferDialog.vue";
const props = defineProps<{ d: Deal; now: number; short?: boolean }>();
const emit = defineEmits<{ done: [Deal] }>();
const me = auth.user?.id || "",
  busy = ref(false);
const live = computed(() => canAct(props.d, me, props.now));
const keys: Record<string, string> = {};
async function act(action: string, title: string) {
  if (busy.value) return;
  const d = props.d,
    k = d.id + ":" + action + ":" + d.revision;
  busy.value = true;
  try {
    let note = "";
    if (action === "REJECT")
      note =
        (
          await ElMessageBox.prompt(
            "可以简要说明原因，例如价格过低或已有安排。",
            title,
            {
              inputPlaceholder: "原因（可选）",
              inputValidator: (s) => !s || s.length <= 240,
            },
          )
        ).value || "";
    else
      await ElMessageBox.confirm(
        action === "ACCEPT"
          ? "确认以 " +
              yuan(d.latest) +
              " 达成 " +
              (d.items?.map((x) => x.title).join("、") || d.title) +
              " 的正式交易？商品将立即占用。"
          : "结束后不能恢复旧报价。",
        title,
        { confirmButtonText: title, cancelButtonText: "取消" },
      );
    const fingerprint = k + note;
    const result = await api<Deal>("/api/negotiations/" + d.id, "POST", {
      request: (keys[fingerprint] ??= crypto.randomUUID()),
      revision: d.revision,
      turn: d.turn,
      action,
      note,
    });
    emit("done", result);
    ElMessage.success(
      result.state === "ACCEPTED" ? "已生成正式交易" : "已更新议价状态",
    );
  } catch (e) {
    if (e !== "cancel" && e !== "close") ElMessage.warning(errorText(e));
  } finally {
    busy.value = false;
    window.dispatchEvent(new Event("nt-chat"));
    window.dispatchEvent(new Event("nt-notice-read"));
  }
}
</script>
<template>
  <div class="deal-actions">
    <template v-if="live">
      <template v-if="d.recipient === me"
        ><el-button
          type="primary"
          :loading="busy"
          @click="act('ACCEPT', '接受报价')"
          >接受报价</el-button
        >
        <OfferDialog
          v-if="d.turn < 10"
          :deal="d"
          @done="emit('done', $event)"
        />
        <el-button :disabled="busy" @click="act('REJECT', '拒绝报价')"
          >拒绝报价</el-button
        ></template
      >
      <el-button v-else :disabled="busy" @click="act('WITHDRAW', '撤回报价')"
        >撤回报价</el-button
      >
      <el-button
        v-if="!short"
        link
        :disabled="busy"
        @click="act('CLOSE', '结束议价')"
        >结束议价</el-button
      >
    </template>
    <RouterLink v-if="d.trade_id" :to="'/trades/' + d.trade_id"
      >查看交易</RouterLink
    >
    <RouterLink v-if="short" :to="'/negotiations/' + d.id">协商记录</RouterLink>
    <RouterLink
      v-else
      :to="'/chat?peer=' + (d.buyer === me ? d.seller : d.buyer)"
      >联系对方</RouterLink
    >
  </div>
</template>
