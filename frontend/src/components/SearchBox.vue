<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, watch } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, query } from "../core/api";
import { auth } from "../core/auth";
import { guestSearches, debounceLatest } from "../core/engagement";
import { errorText } from "../core/display";
const model = defineModel<string>({ required: true });
const emit = defineEmits<{ choose: [] }>();
const history = ref<string[]>([]),
  hot = ref<string[]>([]),
  suggestions = ref<string[]>([]);
const open = ref(false),
  active = ref(-1),
  busy = ref(false),
  root = ref<HTMLElement>(),
  problem = ref("");
const key = "nt_guest_history";
let serial = 0;
function local() {
  try {
    const items: unknown = JSON.parse(localStorage.getItem(key) || "[]");
    return Array.isArray(items)
      ? items.filter((x) => typeof x === "string").slice(0, 20)
      : [];
  } catch {
    return [];
  }
}
async function load() {
  const token = ++serial;
  problem.value = "";
  try {
    const rows = auth.user ? await api<string[]>("/api/my/searches") : local();
    if (token === serial) history.value = rows;
  } catch (e) {
    if (token === serial) problem.value = errorText(e);
  }
}
const suggest = debounceLatest<string>(
  (term) => api<string[]>("/api/products/suggest" + query({ keyword: term })),
  (rows) => {
    suggestions.value = rows;
    active.value = -1;
  },
);
function focus() {
  open.value = true;
  void load();
  suggest(model.value);
}
function close() {
  open.value = false;
  suggest("");
}
function outside(e: Event) {
  if (!root.value?.contains(e.target as Node)) close();
}
onMounted(() => {
  document.addEventListener("pointerdown", outside);
  document.addEventListener("focusin", outside);
  void api<string[]>("/api/products/hot")
    .then((data) => (hot.value = data))
    .catch(() => {});
});
onBeforeUnmount(() => {
  serial++;
  close();
  document.removeEventListener("pointerdown", outside);
  document.removeEventListener("focusin", outside);
});
watch(
  () => auth.user?.id,
  () => {
    serial++;
    history.value = [];
    close();
  },
);
function choose(term: string) {
  model.value = term;
  close();
  emit("choose");
}
function navigate(e: KeyboardEvent) {
  if (e.isComposing) return;
  if (e.key === "Escape") {
    close();
    return;
  }
  const n = suggestions.value.length;
  if (!open.value || !n) return;
  if (e.key === "ArrowDown" || e.key === "ArrowUp") {
    e.preventDefault();
    active.value =
      e.key === "ArrowDown"
        ? (active.value + 1) % n
        : active.value <= 0
          ? n - 1
          : active.value - 1;
  } else if (e.key === "Enter" && active.value >= 0) {
    e.preventDefault();
    choose(suggestions.value[active.value]);
  }
}
function remember(term: string) {
  close();
  if (!term) return;
  if (auth.user)
    void api("/api/my/searches", "POST", { keyword: term }).catch(() =>
      ElMessage.warning("搜索历史暂未保存"),
    );
  else
    try {
      localStorage.setItem(key, JSON.stringify(guestSearches(local(), term)));
    } catch {
      ElMessage.warning("浏览器未允许保存历史");
    }
}
defineExpose({ remember });
async function remove(term?: string) {
  if (busy.value) return;
  busy.value = true;
  try {
    if (!term)
      await ElMessageBox.confirm("清空全部搜索记录？", "搜索历史", {
        confirmButtonText: "清空",
        cancelButtonText: "取消",
      });
    if (auth.user)
      await api(
        "/api/my/searches" + (term ? "/remove" : ""),
        term ? "POST" : "DELETE",
        term ? { keyword: term } : undefined,
      );
    else
      localStorage.setItem(
        key,
        JSON.stringify(term ? local().filter((t) => t !== term) : []),
      );
    await load();
    ElMessage.success("搜索历史已更新");
  } catch (e) {
    if (e !== "cancel" && e !== "close") ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div ref="root" class="lookup">
    <div class="search-line">
      <el-input
        v-model="model"
        placeholder="搜索物品名称或描述"
        clearable
        maxlength="100"
        aria-label="搜索物品"
        @focus="focus"
        @input="
          (v: string) => {
            open = true;
            suggest(v);
          }
        "
        @keydown="navigate"
      />
      <el-button type="primary" native-type="submit">搜索物品</el-button>
    </div>
    <div
      v-if="open && (suggestions.length || history.length || problem)"
      class="results"
    >
      <template v-if="suggestions.length">
        <small>相关商品</small>
        <button
          type="button"
          v-for="(term, index) in suggestions"
          :key="term"
          class="suggestion"
          :class="{ active: index === active }"
          @click="choose(term)"
        >
          {{ term }}
        </button>
      </template>
      <div class="tags" v-if="history.length">
        <small>最近搜索</small
        ><button type="button" :disabled="busy" @click="remove()">清空</button>
      </div>
      <div class="tags">
        <span v-for="term in history" :key="term" class="tag"
          ><button type="button" @click="choose(term)">{{ term }}</button
          ><button
            type="button"
            :disabled="busy"
            :aria-label="'删除 ' + term"
            @click="remove(term)"
          >
            ×
          </button></span
        >
      </div>
      <button type="button" v-if="problem" @click="load">
        历史加载失败，重试
      </button>
    </div>
    <div v-if="hot.length" class="tags hot">
      <small>近七天热搜</small
      ><button
        v-for="term in hot"
        :key="term"
        type="button"
        @click="choose(term)"
      >
        {{ term }}
      </button>
    </div>
  </div>
</template>
<style scoped>
.lookup {
  position: relative;
  grid-column: 1/-1;
}
.search-line {
  display: flex;
  gap: 10px;
}
.results {
  position: absolute;
  left: 0;
  right: 0;
  top: 40px;
  z-index: 16;
  background: white;
  box-shadow: 0 6px 20px #173b251a;
  border: 1px solid #dce6dd;
  border-radius: 12px;
  padding: 16px;
  max-height: min(50vh, 390px);
  overflow: auto;
}
button:not(.el-button) {
  border: none;
  background: none;
  color: #275437;
  cursor: pointer;
  font-size: 14px;
  padding: 8px;
  overflow-wrap: anywhere;
}
button.suggestion {
  display: block;
  text-align: left;
  width: 100%;
}
.tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.tags small {
  color: #576c5e;
}
.tag {
  display: flex;
  background: #f2f6f3;
  border-radius: 8px;
  max-width: 100%;
}
.tags button:hover,
button.suggestion:hover,
button.active {
  background: #e0efe4;
}
.hot {
  margin-top: 6px;
}
</style>
