<script setup lang="ts">
import {
  nextTick,
  computed,
  ref,
  onMounted,
  onBeforeUnmount,
  watch,
} from "vue";
import { api, getSessionVersion } from "../core/api";
import {
  compose,
  mergeDraft,
  readPhotoAdvice,
  topics,
  itemName,
} from "../core/advice";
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
watch(
  () => props.categories,
  () => {
    reset();
    hint.value = "分类已更新，请重新核对建议。";
  },
);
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
    const capabilities = await api<{ text: boolean; vision: boolean }>(
      "/api/assistant/listing/status",
    );
    enabled.value = capabilities.text;
    vision.value = capabilities.vision;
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
  suggestion.value = undefined;
  const raw =
    [
      props.form.description,
      text.value && !props.form.description.includes(text.value)
        ? text.value
        : "",
    ]
      .filter(Boolean)
      .join("\n") || props.form.title;
  const match =
    props.categories
      .filter((c) => c.name.trim().length > 1 && raw.includes(c.name.trim()))
      .sort((a, b) => b.name.trim().length - a.name.trim().length)[0] ??
    props.categories.find((c) =>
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
type ModelDraft = {
  source: string;
  title: string;
  description: string;
  category: string;
  observation: string;
  verify: string;
};
const vision = ref(false),
  allowText = ref(false),
  allowPhoto = ref(false);
const suggestion = ref<ModelDraft>();
const photoAdvice = ref<ReturnType<typeof readPhotoAdvice>>();
watch(image, () => {
  photoAdvice.value = undefined;
});
function invalidate() {
  cancel();
  allowText.value = false;
  allowPhoto.value = false;
}
watch(
  [
    text,
    style,
    image,
    () => props.form.title,
    () => props.form.description,
    () => props.form.defects,
  ],
  invalidate,
);
watch([allowText, allowPhoto], () => {
  if (working.value) cancel();
});
async function thumbnail(url: string) {
  const img = new Image();
  img.src = url;
  await img.decode();
  const scale = Math.min(
    1,
    768 / Math.max(img.naturalWidth, img.naturalHeight),
  );
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(img.naturalWidth * scale));
  canvas.height = Math.max(1, Math.round(img.naturalHeight * scale));
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("preview");
  ctx.fillStyle = "white";
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
  const jpeg = canvas.toDataURL("image/jpeg", 0.76).split(",")[1];
  if (!jpeg || jpeg.length > 600000) throw new Error("size");
  return jpeg;
}
async function modelDraft() {
  if (
    !allowText.value ||
    working.value ||
    props.busy ||
    !enabled.value ||
    session !== getSessionVersion()
  )
    return;
  consent.value = false;
  await nextTick();
  if (working.value || !allowText.value) return;
  cancel();
  const request = (active = new AbortController());
  const brief = text.value.trim().replace(/[\r\n]+/g, " ");
  const withPhoto = vision.value && allowPhoto.value && !!image.value;
  if (withPhoto) photoAdvice.value = undefined;
  working.value = true;
  let prepared = false;
  try {
    const jpeg = withPhoto ? await thumbnail(image.value) : "";
    if (request.signal.aborted) return;
    prepared = true;
    const data = await api<ModelDraft>(
      "/api/assistant/listing/draft",
      "POST",
      {
        brief: withPhoto ? "" : brief,
        style: withPhoto ? "精简" : style.value,
        consent: true,
        photoConsent: withPhoto,
        jpeg,
      },
      undefined,
      request.signal,
    );
    if (request.signal.aborted || session !== getSessionVersion()) return;
    if (data.source === "RULE") {
      hint.value =
        "模型未返回有效草稿。请检查隐私信息、调用额度或配置，仍可使用本地建议。";
      return;
    }
    // Image output cannot enter the draft, form, undo stack or text-only prompt.
    if (withPhoto) {
      photoAdvice.value = readPhotoAdvice(data);
      if (!photoAdvice.value) hint.value = "图片观察不完整，请自行核实。";
      return;
    }
    if (data.observation?.trim()) {
      hint.value = "文字回复含图片推测，未生成草稿。";
      return;
    }
    const category = props.categories.find(
      (c) => c.name.trim() === data.category,
    );
    const original = [props.form.description, text.value]
      .filter(Boolean)
      .join("\n");
    draft.value = {
      ...snapshot(),
      title: data.title,
      categoryId:
        category?.id || draft.value?.categoryId || props.form.categoryId,
      description: compose(
        mergeDraft(data.description, original),
        props.form.defects,
        style.value,
      ),
    };
    suggestion.value = data;
  } catch {
    if (!request.signal.aborted)
      hint.value = prepared
        ? "模型暂时不可用，保留原表单，可继续本地整理。"
        : "图片处理失败，请取消图片授权后用文字生成。";
  } finally {
    if (active === request) {
      working.value = false;
      allowText.value = false;
      allowPhoto.value = false;
    }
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
      本地建议不外发资料。{{
        vision
          ? "选图默认只在本机预览，需另行授权才会发送压缩副本。"
          : "暂无图片理解，选图仅供对照，不上传。"
      }}正式图片仍在保存后添加。
    </p>
    <input
      type="file"
      accept="image/jpeg,image/png,image/webp"
      aria-label="发布助手图片"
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
    <section v-if="enabled" class="ai-panel">
      <strong>模型草稿 · 需本人核实</strong>
      <p>
        文字草稿仅发送补充文字（最多 300
        字）和风格。图片观察仅发送图片副本，不读取文字草稿。两项分别调用，可能计费。请先删除私人资料。
      </p>
      <label
        ><input
          type="checkbox"
          v-model="allowText"
        />同意按所选方式调用模型一次</label
      >
      <label v-if="vision && image"
        ><input
          type="checkbox"
          v-model="allowPhoto"
        />本次仅发送图片副本。我有权使用该图，已检查无人脸、票据、地址或隐私文字</label
      >
      <el-button
        :disabled="
          busy ||
          working ||
          !allowText ||
          (!text.trim() && !allowPhoto) ||
          (!allowPhoto && text.trim().length > 300)
        "
        @click="modelDraft"
        >{{ allowPhoto ? "查看图片推测" : "生成文字草稿" }}</el-button
      >
    </section>
    <aside v-if="photoAdvice" class="photo-advice" aria-live="polite">
      <strong>图片推测 · 仅供核实</strong>
      <p>{{ photoAdvice.observation }}</p>
      <p>可能的分类：{{ photoAdvice.category }}，请核实后手动选择。</p>
      <p>待核实：{{ photoAdvice.verify }}</p>
      <p>以上内容不会填入商品或文字草稿。请在上方自行填写已确认的事实。</p>
      <el-button @click="photoAdvice = undefined">关闭图片推测</el-button>
    </aside>
    <p v-if="enabled && item">
      <label
        ><input
          type="checkbox"
          v-model="consent"
        />仅为下方「生成建议」另行授权，将物品类型「{{
          item
        }}」发给配置的模型以选择核实项，不发送描述、图片、价格和账号。取消勾选仅在本地处理。</label
      >
    </p>
    <p v-else-if="!enabled">仅本地处理 · 暂无可用的模型提示</p>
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
      <b
        >{{
          suggestion
            ? suggestion.source === "REMOTE"
              ? "云端模型草稿"
              : "本机模型草稿"
            : "本地草稿"
        }}
        · 建议标签 {{ suggestion?.category || item || "待确认" }}</b
      >
      <p>
        需本人核实型号、规格、配件、维修和功能状态。{{
          ["显示器", "电脑", "键盘", "耳机"].includes(item)
            ? "建议补齐接口和连接方式。"
            : item === "书籍"
              ? "建议补齐版次和笔记情况。"
              : "建议补齐尺寸和使用情况。"
        }}请保留原有瑕疵，未确认的信息留空。
      </p>
      <p v-if="suggestion">需本人核实：{{ suggestion.verify }}</p>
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
.ai-panel {
  padding: 14px;
  background: #fff;
  border: 1px solid #b6d7ce;
  border-radius: 12px;
  margin: 12px 0;
}
.ai-panel label {
  display: block;
  margin: 8px 0;
}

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
.photo-advice {
  margin: 12px 0;
  padding: 12px 16px;
  border-left: 3px solid var(--el-color-warning);
  background: var(--el-color-warning-light-9);
  overflow-wrap: anywhere;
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
