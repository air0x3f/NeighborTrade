<script setup lang="ts">
import { ref, computed } from "vue";
import { interpret, swapDraft } from "../core/advice";
import { conditions } from "../core/display";
const props = defineProps<{ swap?: boolean }>();
const emit = defineEmits<{
  search: [Record<string, string>];
  wish: [ReturnType<typeof swapDraft>["draft"]];
}>();
const phrase = ref(""),
  shown = ref(false),
  removed = ref<string[]>([]);
const search = computed(() => interpret(phrase.value));
const wish = computed(() => swapDraft(phrase.value));
const parsed = computed(() => (props.swap ? wish.value : search.value));
const fields = computed(() =>
  Object.fromEntries(
    Object.entries(search.value.values).filter(
      ([key]) => !removed.value.includes(key),
    ),
  ),
);
const labels: Record<string, string> = {
  keyword: "关键词",
  minPrice: "最低价",
  maxPrice: "最高价",
  conditionCode: "成色",
  publishedDays: "最近天数",
  deliveryMode: "交付",
  sort: "排序",
  intentType: "意向",
};
const words: Record<string, string> = {
  ...conditions,
  MEET: "面交",
  MAIL: "邮寄",
  ANY: "不限",
  SALE: "出售",
  EXCHANGE: "交换",
  GIFT: "赠送",
  newest: "最新",
  price_asc: "价格升序",
  price_desc: "价格降序",
};
function parse() {
  removed.value = [];
  shown.value = true;
}
</script>
<template>
  <details class="intent">
    <summary>
      {{ swap ? "一句话整理换物条件" : "帮我筛选 · 自然语言搜索" }}
    </summary>
    <p>
      本地规则解析，不使用定位。确认后可在下方修改{{
        swap ? "，保存意愿才会参与匹配。" : "，分类和地区请手动选择后再搜索。"
      }}
    </p>
    <el-input
      v-model="phrase"
      :placeholder="
        swap
          ? '想换两件九成新耳机，可以面交'
          : '本校 200 元以内、近七天发布、可以面交的九成新显示器'
      "
      maxlength="200"
      clearable
      @input="shown = false"
      @keyup.enter="parse"
    />
    <el-button @click="parse" :disabled="!phrase.trim()">解析条件</el-button>
    <el-button
      text
      @click="
        phrase = '';
        shown = false;
      "
      >重置草稿</el-button
    >
    <div v-if="shown" aria-live="polite">
      <p v-for="n in [...parsed.notes, ...parsed.errors]" :key="n">{{ n }}</p>
      <template v-if="!parsed.errors.length">
        <template v-if="swap"
          ><p>
            想得到 {{ wish.draft.keywords }} · {{ wish.draft.count }} 件 ·
            {{ words[wish.draft.mode] }} · 最低成色
            {{
              ["不限", "较差", "正常使用痕迹", "良好", "近全新", "全新"][
                wish.draft.minimum
              ]
            }}
          </p>
          <el-button
            type="primary"
            @click="
              emit('wish', wish.draft);
              shown = false;
            "
            >填入意愿草稿</el-button
          ></template
        >
        <template v-else
          ><div class="chips">
            <el-tag
              v-for="(v, k) in fields"
              :key="k"
              closable
              @close="removed.push(String(k))"
              >{{ labels[k] }} · {{ words[v] || v }}</el-tag
            >
          </div>
          <el-button
            type="primary"
            :disabled="!Object.keys(fields).length"
            @click="
              emit('search', fields);
              shown = false;
            "
            >填入筛选条件</el-button
          ></template
        >
      </template>
    </div>
  </details>
</template>
<style scoped>
.intent {
  padding: 14px 16px;
  border-radius: 12px;
  background: #eef6f3;
  color: #265248;
  line-height: 1.6;
  font-size: 14px;
  overflow-wrap: anywhere;
  margin: 12px 0;
  min-width: 0;
}
summary {
  cursor: pointer;
  font-weight: 650;
}
.el-button {
  margin-top: 10px;
}
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
}
.chips .el-tag {
  max-width: 100%;
  height: auto;
  min-height: 26px;
  white-space: normal;
}
</style>
