<script setup lang="ts">
import { ref } from "vue";
import { ElMessage } from "element-plus";
import { useRoute, useRouter } from "vue-router";
import { auth, hasRole } from "../core/auth";
import { errorText } from "../core/display";
import { changeFavorite } from "../core/engagement";
const props = defineProps<{ id: string; saved: boolean; compact?: boolean }>();
const emit = defineEmits<{ change: [saved: boolean] }>();
const busy = ref(false),
  route = useRoute(),
  router = useRouter();
async function toggle() {
  if (busy.value) return;
  if (!auth.user) {
    await router.push({ path: "/login", query: { next: route.fullPath } });
    return;
  }
  if (!hasRole("USER")) {
    ElMessage.warning("当前账号无收藏权限");
    return;
  }
  busy.value = true;
  try {
    const next = await changeFavorite(props.id, props.saved);
    emit("change", next);
    ElMessage.success(next ? "已加入收藏" : "已取消收藏");
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <button
    type="button"
    :class="['heart', { saved, compact }]"
    :aria-pressed="saved"
    :aria-label="saved ? '取消收藏' : '收藏商品'"
    :disabled="busy"
    @click.stop.prevent="toggle"
  >
    <svg width="21" height="21" viewBox="0 0 24 24" aria-hidden="true">
      <path
        d="M12 21 3.6 12.6A5.9 5.9 0 0 1 12 4.4a5.9 5.9 0 0 1 8.4 8.2Z"
        :fill="saved ? 'currentColor' : 'none'"
        stroke="currentColor"
        stroke-width="1.8"
        stroke-linejoin="round"
      />
    </svg>
    <span v-if="!compact">{{ saved ? "已收藏" : "收藏" }}</span>
  </button>
</template>
<style scoped>
.heart {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 40px;
  min-width: 40px;
  padding: 0 14px;
  border: 1px solid #d6e2da;
  border-radius: 22px;
  background: #fff;
  color: #315844;
  cursor: pointer;
  font: inherit;
  font-size: 14px;
}
.compact {
  padding: 0;
  position: absolute;
  right: 10px;
  top: 10px;
  z-index: 2;
  box-shadow: 0 1px 4px #18352818;
}
.heart:hover,
.saved {
  color: #b23c47;
  background: #fff8f7;
}
.heart:disabled {
  opacity: 0.65;
}
</style>
