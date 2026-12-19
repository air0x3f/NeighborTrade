<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from "vue";
import { base } from "../core/chat";
import { getAccessToken, asId } from "../core/api";
const props = defineProps<{ id: string; record?: boolean }>();
const src = ref(""),
  big = ref(""),
  error = ref(false);
function closeImage() {
  URL.revokeObjectURL(big.value);
  big.value = "";
}
let ctrl = new AbortController();
function clear() {
  ctrl.abort();
  ctrl = new AbortController();
  URL.revokeObjectURL(src.value);
  URL.revokeObjectURL(big.value);
  src.value = big.value = "";
}
async function load(small: boolean) {
  const { signal } = ctrl;
  try {
    const r = await fetch(
      base +
        (props.record
          ? "/records/" + asId(props.id) + "/image"
          : "/images/" + asId(props.id) + "?small=" + small),
      { headers: { Authorization: "Bearer " + getAccessToken() }, signal },
    );
    if (!r.ok) throw new Error();
    const blob = await r.blob();
    if (!signal.aborted) {
      const target = small ? src : big;
      URL.revokeObjectURL(target.value);
      target.value = URL.createObjectURL(blob);
    }
  } catch {
    if (!signal.aborted) error.value = true;
  }
}
watch(
  () => props.id,
  () => {
    clear();
    error.value = false;
    void load(true);
  },
  { immediate: true },
);
onBeforeUnmount(clear);
</script>
<template>
  <button type="button" class="im-photo" @click="load(false)">
    <img v-if="src" :src="src" alt="查看聊天图片" /><span v-else>{{
      error ? "图片不可用" : "读取图片中"
    }}</span>
  </button>
  <el-dialog
    :model-value="!!big"
    append-to-body
    width="min(92vw,760px)"
    title="图片详情"
    @close="closeImage"
    ><img :src="big" style="max-width: 100%; max-height: 70vh" alt="图片原图"
  /></el-dialog>
</template>
