<script setup lang="ts">
import { computed, ref, reactive, onMounted } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { api } from "../core/api";
import {
  root,
  dimensions,
  dims,
  tags,
  type Scores,
  type Trade,
  type Mine,
} from "../core/community";
import { errorText } from "../core/display";
const props = defineProps<{ row: Trade }>(),
  emit = defineEmits(["changed"]);
const preferencesLoaded = ref(false);
const score = ref(0),
  content = ref(""),
  selected = ref<string[]>([]),
  anonymous = ref(true),
  publish = ref(false),
  scores = reactive<Scores>({}),
  busy = ref(false);
const keys = computed(() =>
  dimensions(props.row.buyer, props.row.tradeType, props.row.mail),
);
const options = computed(() =>
  Object.keys(tags).filter(
    (k) =>
      (k !== "SWAP" || props.row.tradeType === "EXCHANGE") &&
      (!props.row.mail || !["DELAY", "PUNCTUAL"].includes(k)),
  ),
);
onMounted(async () => {
  if (!props.row.dueAt) {
    preferencesLoaded.value = true;
    return;
  }
  try {
    const s = (await api<Mine>(root)).settings;
    anonymous.value = s.anonymousReviews;
    publish.value = s.publicReviews;
  } catch {
    ElMessage.warning("隐私偏好加载失败，本次默认仅双方可见");
  } finally {
    preferencesLoaded.value = true;
  }
});
async function submit() {
  if (busy.value || !score.value) return;
  busy.value = true;
  try {
    const confirmed = await ElMessageBox.confirm(
      (publish.value
        ? "解锁后公开评分、标签、正文及后续回复与追加，" +
          (anonymous.value ? "隐藏署名。" : "显示公开身份。")
        : "正文仅双方可见。") + "评分计入统计，提交后不可修改。",
      "确认提交评价",
    ).catch(() => false);
    if (!confirmed) return;
    const values = Object.fromEntries(
      Object.entries(scores).filter(([, v]) => v),
    );
    await api(
      "/api/reservations/" + props.row.reservationId + "/reviews",
      "POST",
      {
        rating: score.value,
        content: content.value.trim() || null,
        ...values,
        tags: selected.value,
        anonymous: anonymous.value,
        publicBody: publish.value,
      },
    );
    ElMessage.success("评价已提交");
    emit("changed");
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <el-skeleton v-if="!preferencesLoaded" animated /><el-form
    v-else
    class="nt-compose"
    label-position="top"
    @submit.prevent="submit"
  >
    <label
      >综合评分（必填）<el-rate v-model="score" aria-label="综合评分"
    /></label>
    <template v-if="row.dueAt"
      ><small>分项和标签为选填。双方都评价或期限结束后解锁。</small>
      <label v-for="k in keys" :key="k"
        >{{ dims[k]
        }}<el-rate v-model="scores[k]" clearable :aria-label="dims[k]"
      /></label>
      <el-checkbox-group
        v-model="selected"
        :max="5"
        aria-label="最多选择五个标签"
        ><el-checkbox v-for="k in options" :key="k" :value="k">{{
          tags[k]
        }}</el-checkbox></el-checkbox-group
      >
      <el-checkbox v-model="publish">解锁后公开正文及互动</el-checkbox
      ><el-checkbox v-if="publish" v-model="anonymous">对访客匿名</el-checkbox>
    </template>
    <p v-else>历史交易沿用原有规则，正文仅双方可见。</p>
    <el-input
      type="textarea"
      v-model="content"
      :rows="3"
      maxlength="2000"
      show-word-limit
      placeholder="描述实际体验，请勿填写联系方式、地址或其他私人信息"
    />
    <el-button
      type="primary"
      native-type="submit"
      :disabled="!score"
      :loading="busy"
      >提交评价</el-button
    >
  </el-form>
</template>
