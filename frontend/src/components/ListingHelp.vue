<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount, watch } from "vue";
import { api, getSessionVersion } from "../core/api";
import { compose, topics, itemName } from "../core/advice";
import type { Category } from "../core/models";
type Draft = {
  title: string;
  description: string;
  categoryId: string;
  price: number;
};
const props = defineProps<{
  form: Draft & { conditionCode: string; defects: string; intentType: string };
  categories: Category[];
  busy: boolean;
}>();
const text = ref(""),
  style = ref("润色"),
  enabled = ref(false),
  consent = ref(false),
  hint = ref(""),
  image = ref(""),
  working = ref(false),
  waiting = ref(false);
const draft = ref<Draft>(),
  history = ref<Partial<Draft>[]>([]),
  guide = ref<{ band: string; lower: number; median: number; upper: number }>(),
  msg = ref("");
const source = computed(() =>
  [props.form.title, props.form.description, text.value]
    .filter(Boolean)
    .join("\n"),
);
const item = computed(() => itemName(source.value));
const session = getSessionVersion();
let active: AbortController | undefined,
  priceRequest: AbortController | undefined;
function cancel() {
  active?.abort();
  working.value = false;
  hint.value = "";
}
function reset() {
  cancel();
  draft.value = undefined;
}
watch([text, style, () => props.form.defects], reset);
watch(consent, cancel);
watch(item, () => {
  consent.value = false;
  cancel();
});
watch(
  [
    () => props.form.categoryId,
    () => props.form.conditionCode,
    () => props.form.intentType,
  ],
  () => {
    priceRequest?.abort();
    guide.value = undefined;
    msg.value = "";
    waiting.value = false;
  },
);
onMounted(async () => {
  try {
    enabled.value = (
      await api<{ text: boolean }>("/api/assistant/listing/status")
    ).text;
  } catch {
    enabled.value = false;
  }
});
onBeforeUnmount(() => {
  cancel();
  priceRequest?.abort();
});
function snapshot(): Draft {
  const { title, description, categoryId, price } = props.form;
  return { title, description, categoryId, price };
}
function accept<K extends keyof Draft>(key: K, value: Draft[K]) {
  if (session !== getSessionVersion() || props.busy) return;
  history.value.push({ [key]: props.form[key] });
  Object.assign(props.form, { [key]: value });
}
async function generate() {
  cancel();
  const raw =
    [
      props.form.description,
      text.value && !props.form.description.includes(text.value)
        ? text.value
        : "",
    ]
      .filter(Boolean)
      .join("\n") || props.form.title;
  const match = props.categories.find((c) =>
    c.name.trim().endsWith(topics[item.value] || "未匹配"),
  );
  draft.value = {
    ...snapshot(),
    title: props.form.title || raw.split(/[，。；\n]/)[0]!.slice(0, 200),
    description: compose(raw, props.form.defects, style.value),
    categoryId: match?.id || props.form.categoryId,
  };
  if (!enabled.value || !consent.value || !item.value) return;
  const request = (active = new AbortController());
  working.value = true;
  const before = source.value;
  try {
    const data = await api<{ source: string; topic: string }>(
      "/api/assistant/listing",
      "POST",
      { item: item.value, consent: true },
      undefined,
      request.signal,
    );
    if (
      !request.signal.aborted &&
      session === getSessionVersion() &&
      before === source.value
    )
      hint.value = data.topic
        ? (data.source === "REMOTE" ? "云端模型" : "本机模型") +
          "建议核实：" +
          data.topic
        : "模型未提供有效建议，已使用本地规则";
  } catch {
    if (!request.signal.aborted) hint.value = "模型不可用，已使用本地规则";
  } finally {
    if (active === request) working.value = false;
  }
}
async function assess() {
  if (waiting.value) return;
  waiting.value = true;
  msg.value = "";
  guide.value = undefined;
  const request = (priceRequest = new AbortController());
  try {
    const data = await api<NonNullable<typeof guide.value>>(
      "/api/my/price-guide?categoryId=" +
        props.form.categoryId +
        "&condition=" +
        props.form.conditionCode,
      "GET",
      undefined,
      undefined,
      request.signal,
    );
    if (!request.signal.aborted && session === getSessionVersion())
      guide.value = data;
  } catch {
    if (!request.signal.aborted) msg.value = "暂时无法查询，仍可手动填写";
  } finally {
    if (priceRequest === request) waiting.value = false;
  }
}
function preview(e: Event) {
  const file = (e.target as HTMLInputElement).files?.[0];
  if (image.value) URL.revokeObjectURL(image.value);
  image.value = "";
  if (!file) return;
  if (
    !["image/png", "image/jpeg", "image/webp"].includes(file.type) ||
    file.size > 5242880
  ) {
    msg.value = "请选择 5 MB 内的常用图片";
    return;
  }
  image.value = URL.createObjectURL(file);
}
onBeforeUnmount(() => {
  if (image.value) URL.revokeObjectURL(image.value);
});
</script>
<template>
  <details class="help">
    <summary>发布助手 · 整理描述与挂牌参考</summary>
    <p>
      本地规则只整理本人提供的文字。暂无图片理解，选图仅供对照，不上传。正式图片仍在保存后添加。
    </p>
    <input
      type="file"
      accept="image/jpeg,image/png,image/webp"
      aria-label="本地对照图片"
      @change="preview"
    />
    <img
      v-if="image"
      :src="image"
      alt="本机对照图"
      @error="msg = '预览失败，请继续填写文字'"
    />
    <el-input
      v-model="text"
      type="textarea"
      maxlength="800"
      placeholder="例如：机械键盘，两个键帽磨损，附数据线"
    />
    <el-radio-group v-model="style"
      ><el-radio-button
        v-for="v in ['润色', '精简', '分段']"
        :key="v"
        :value="v"
        >{{ v }}</el-radio-button
      ></el-radio-group
    >
    <p v-if="enabled && item">
      <label
        ><input type="checkbox" v-model="consent" />同意将物品类型「{{
          item
        }}」发给配置的模型以选择核实项，不发送描述、图片、价格和账号。取消勾选仅在本地处理。</label
      >
    </p>
    <p v-else>仅本地处理 · 暂无可用的模型提示</p>
    <div class="tools">
      <el-button
        type="primary"
        :disabled="!source.trim() || working || busy"
        @click="generate"
        >生成建议</el-button
      >
      <el-button v-if="working" @click="cancel">取消等待</el-button>
      <el-button
        v-if="history.length"
        :disabled="busy"
        @click="Object.assign(form, history.pop())"
        >撤销采纳</el-button
      >
      <el-button
        v-if="history.length"
        :disabled="busy"
        @click="
          for (const prior of history.reverse()) Object.assign(form, prior);
          history = [];
        "
        >恢复原稿</el-button
      >
    </div>
    <p role="status">{{ hint }} {{ msg }}</p>
    <div v-if="draft" class="compare">
      <b>本地草稿 · 建议标签 {{ item || "待确认" }}</b>
      <p>
        需本人核实型号、规格、配件、维修和功能状态。{{
          ["显示器", "电脑", "键盘", "耳机"].includes(item)
            ? "建议补齐接口和连接方式。"
            : item === "书籍"
              ? "建议补齐版次和笔记情况。"
              : "建议补齐尺寸和使用情况。"
        }}请保留原有瑕疵，未确认的信息留空。
      </p>
      <p>已提供缺陷：{{ form.defects || "待补充" }}</p>
      <p>原标题：{{ form.title || "未填" }}</p>
      <el-input
        v-model="draft.title"
        maxlength="200"
        aria-label="建议标题"
      /><el-button
        :disabled="!draft.title.trim() || busy"
        @click="accept('title', draft.title)"
        >采纳标题</el-button
      >
      <p>
        原分类：{{
          categories.find((c) => c.id === form.categoryId)?.name || "未填"
        }}
      </p>
      <el-select v-model="draft.categoryId" placeholder="请核实分类"
        ><el-option
          v-for="c in categories"
          :key="c.id"
          :value="c.id"
          :label="c.name"
      /></el-select>
      <el-button
        :disabled="!draft.categoryId || busy"
        @click="accept('categoryId', draft.categoryId)"
        >采纳分类</el-button
      >
      <p>原描述：{{ form.description || "未填" }}</p>
      <el-input
        type="textarea"
        v-model="draft.description"
        :rows="4"
        aria-label="建议描述"
      />
      <el-button
        :disabled="
          busy || !draft.description.trim() || draft.description.length > 10000
        "
        @click="accept('description', draft.description)"
        >采纳描述</el-button
      >
      <el-button @click="reset">跳过其余建议</el-button>
    </div>
    <div v-if="form.intentType === 'SALE'">
      <p>
        挂牌参考 · 请先选择分类和成色。近 90
        天同类同成色公开在售，排除占用、演示标识及 1 至 100000
        元范围外的样本。至少 10 条、5 位卖家。未区分具体型号，实际成交可能不同。
      </p>
      <el-button
        :disabled="!form.categoryId || busy"
        :loading="waiting"
        @click="assess"
        >查看挂牌参考</el-button
      >
      <div v-if="guide" role="status">
        <p v-if="guide.band === 'INSUFFICIENT'">暂无可靠参考</p>
        <template v-else
          ><p>
            {{ guide.band }} 条 · 中间一半 ¥{{ guide.lower }} 至 ¥{{
              guide.upper
            }}
            · 挂牌中位数 ¥{{ guide.median }}
          </p>
          <el-button :disabled="busy" @click="accept('price', guide.median)"
            >采纳挂牌中位数</el-button
          ></template
        >
      </div>
    </div>
  </details>
</template>
<style scoped>
.help {
  background: #f3f8f6;
  border: 1px solid #cfe4de;
  border-radius: 16px;
  padding: 16px;
  margin-bottom: 20px;
  color: #244a41;
  overflow-wrap: anywhere;
  font-size: 14px;
  line-height: 1.65;
}
summary {
  cursor: pointer;
  font-weight: 700;
}
input,
img {
  max-width: 100%;
}
img {
  display: block;
  max-height: 120px;
}
.tools {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.tools button {
  margin: 0;
}
.compare {
  background: white;
  padding: 12px;
  border-radius: 12px;
}
.el-radio-group,
.compare button,
.el-textarea {
  margin-top: 10px;
}
</style>
