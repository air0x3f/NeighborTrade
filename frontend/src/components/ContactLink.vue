<script setup lang="ts">
import { auth, hasRole } from "../core/auth";
import { api } from "../core/api";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { base, chatError } from "../core/chat";
const p = defineProps<{
  peer?: string;
  product?: string;
  trade?: string;
  label?: string;
  block?: boolean;
}>();
const router = useRouter();
async function contact() {
  try {
    const peer =
      p.peer ||
      (await api<{ seller: { id: string } }>("/api/products/" + p.product))
        .seller.id;
    if (peer === auth.user?.id) return ElMessage.info("不能联系自己");
    await router.push({
      path: "/chat",
      query: { peer, product: p.product, trade: p.trade },
    });
  } catch (e) {
    ElMessage.warning(chatError(e));
  }
}
async function blockUser() {
  if (
    !(await ElMessageBox.confirm(
      "拉黑将取消双方关注并停止私聊，正式交易仍需处理。",
      "拉黑用户",
    ).catch(() => false))
  )
    return;
  try {
    await api(base + "/blocks/" + p.peer + "?on=true", "PUT");
    ElMessage.success("已拉黑，可在私聊设置解除");
    window.dispatchEvent(new Event("nt-community"));
  } catch (e) {
    ElMessage.warning(chatError(e));
  }
}
</script>
<template>
  <span
    v-if="(!auth.user || hasRole('USER')) && (!peer || auth.user?.id !== peer)"
    class="im-links"
    ><button type="button" class="im-contact" @click.prevent.stop="contact">
      {{ label || "联系卖家" }}</button
    ><button
      type="button"
      class="im-link"
      v-if="block && peer && auth.user"
      @click.prevent.stop="blockUser"
    >
      拉黑
    </button></span
  >
</template>
