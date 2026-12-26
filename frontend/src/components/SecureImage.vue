<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from "vue";
import { getAccessToken, imageBlob, listingImage } from "../core/api";
const props = defineProps<{
  src?: string | null;
  alt?: string;
  private?: boolean;
  lazy?: boolean;
}>();
const url = ref(""),
  failed = ref(false);
let controller: AbortController | undefined;
let objectUrl = "";
function dispose() {
  controller?.abort();
  if (objectUrl) URL.revokeObjectURL(objectUrl);
  objectUrl = "";
}
watch(
  () => [props.src, props.private],
  async () => {
    dispose();
    failed.value = false;
    url.value = "";
    if (!props.src) return;
    if (!props.private && !getAccessToken()) {
      if (/^\/api\/products\/\d+\/images\/\d+$/.test(props.src))
        url.value = props.src;
      else failed.value = true;
      return;
    }
    controller = new AbortController();
    const active = controller;
    try {
      const blob = await (props.private ? imageBlob : listingImage)(
        props.src,
        active.signal,
      );
      if (active.signal.aborted) return;
      objectUrl = URL.createObjectURL(blob);
      url.value = objectUrl;
    } catch {
      if (!active.signal.aborted) failed.value = true;
    }
  },
  { immediate: true },
);
onBeforeUnmount(dispose);
</script>
<template>
  <div class="secure-image">
    <img
      v-if="url && !failed"
      :src="url"
      :loading="lazy ? 'lazy' : 'eager'"
      decoding="async"
      :alt="alt || '商品图片'"
      @error="failed = true"
    />
    <div v-else class="image-placeholder">
      <span class="placeholder-mark">物</span
      ><span>{{ failed ? "图片暂不可用" : "暂无图片" }}</span>
    </div>
  </div>
</template>
