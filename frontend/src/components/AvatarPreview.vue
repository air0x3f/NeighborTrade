<script setup lang="ts">
import { watch, ref } from "vue";
import { pendingAvatar } from "../core/api";
const props = defineProps<{ owner: string; id: string }>(),
  src = ref(""),
  failed = ref(false);
watch(
  () => [props.owner, props.id],
  async (_, __, clean) => {
    const controller = new AbortController();
    let url = "";
    clean(() => {
      controller.abort();
      if (url) URL.revokeObjectURL(url);
    });
    src.value = "";
    failed.value = false;
    try {
      const blob = await pendingAvatar(
        props.owner,
        props.id,
        controller.signal,
      );
      if (!controller.signal.aborted)
        src.value = url = URL.createObjectURL(blob);
    } catch {
      if (!controller.signal.aborted) failed.value = true;
    }
  },
  { immediate: true },
);
</script>
<template>
  <img v-if="src" class="nt-preview" alt="待审核头像" :src="src" /><span
    v-else
    >{{ failed ? "预览失败，请刷新" : "正在加载预览" }}</span
  >
</template>
