<script setup lang="ts">
import { onMounted, ref, reactive, computed } from "vue";
import { api } from "../core/api";
import type { Category } from "../core/models";
import { type Demand, type Option, methods } from "../core/demands";
import { regions } from "../core/regions";
import { errorText, conditions } from "../core/display";
import { cents } from "../core/trading";
const props = defineProps<{ item?: Demand; categories: Category[] }>(),
  emit = defineEmits<{ saved: [string] }>(),
  d = props.item;
const form = reactive({
  id: d?.id,
  revision: d?.revision || 0,
  title: d?.title || "",
  kind: d?.kind || "BUY",
  category: d?.category_id || "",
  details: d?.details || "",
  brand: d?.brand || "",
  model: d?.model_name || "",
  quality: d?.quality || "",
  delivery: d?.delivery || "ANY",
  min: String(d?.budget_min ?? ""),
  max: String(d?.budget_max ?? ""),
  offered: d?.offered_id || "",
  quantity: d?.quantity || 1,
  days: 30,
  removePhoto: false,
});
const location = ref<string[]>(
    d ? [d.province, d.city, d.area_name].filter(Boolean) : [],
  ),
  items = ref<Option[]>([]),
  error = ref(""),
  photo = ref<string>(),
  busy = ref(false);
const swap = computed(() => form.kind === "SWAP");
onMounted(async () => {
  try {
    items.value = await api("/api/demands/options");
  } catch (e) {
    error.value = errorText(e);
  }
});
async function file(event: Event) {
  photo.value = undefined;
  error.value = "";
  const file = (event.target as HTMLInputElement).files?.[0];
  if (!file) return;
  if (file.size > 2097152) {
    error.value = "参考图不能超过 2 MB";
    return;
  }
  const reader = new FileReader();
  busy.value = true;
  reader.onload = () => {
    photo.value = String(reader.result).split(",")[1];
  };
  reader.onerror = () => {
    error.value = "图片读取失败";
  };
  reader.onloadend = () => {
    busy.value = false;
  };
  reader.readAsDataURL(file);
}
async function save() {
  if (busy.value) return;
  if (
    !form.title.trim() ||
    !form.details.trim() ||
    !form.category ||
    !form.quantity ||
    !form.days
  ) {
    error.value = "请填写标题、分类、要求、数量及期限";
    return;
  }
  if (
    swap.value
      ? !form.offered
      : (cents(form.max) ?? 0n) <= 0n ||
        (!!form.min &&
          (cents(form.min) === null || cents(form.min)! > cents(form.max)!))
  ) {
    error.value = swap.value
      ? "请选择本人的可交换商品"
      : "请检查预算范围，金额最多两位小数";
    return;
  }
  busy.value = true;
  try {
    const [province, city, area] = location.value || [];
    const id = await api<string>("/api/demands", "POST", {
      ...form,
      province,
      city,
      area,
      photo: photo.value,
      offered: swap.value ? form.offered : null,
      min: swap.value ? null : form.min || null,
      max: swap.value ? null : form.max,
      quantity: swap.value ? 1 : form.quantity,
    });
    emit("saved", String(id));
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="deal-form">
    <el-radio-group v-model="form.kind"
      ><el-radio-button value="BUY">求购</el-radio-button
      ><el-radio-button value="SWAP">求换</el-radio-button></el-radio-group
    >
    <p class="deal-caption">
      草稿提交审核后才能展示。请勿填写联系方式、外链或详细地址。
    </p>
    <label
      >标题<el-input
        v-model="form.title"
        maxlength="100"
        placeholder="想找什么物品"
    /></label>
    <div class="deal-fields">
      <label
        >分类<el-select v-model="form.category" filterable
          ><el-option
            v-for="c in categories"
            :key="c.id"
            :value="c.id"
            :label="c.name" /></el-select
      ></label>
      <label
        >成色<el-select v-model="form.quality" clearable placeholder="不限"
          ><el-option
            v-for="(v, k) in conditions"
            :key="k"
            :value="k"
            :label="v" /></el-select
      ></label>
      <label>品牌<el-input v-model="form.brand" maxlength="50" /></label
      ><label>型号<el-input v-model="form.model" maxlength="80" /></label>
      <label
        >地区<el-cascader
          v-model="location"
          :options="regions"
          clearable
          filterable
          :props="{ checkStrictly: true }"
      /></label>
      <label
        >交接方式<el-select v-model="form.delivery"
          ><el-option
            v-for="(v, k) in methods"
            :key="k"
            :value="k"
            :label="v" /></el-select
      ></label>
      <label
        >有效天数<el-input-number
          v-model="form.days"
          :min="1"
          :max="90"
          :precision="0"
      /></label>
      <template v-if="!swap">
        <label
          >预算下限<el-input
            v-model="form.min"
            inputmode="decimal"
            placeholder="选填" /></label
        ><label
          >预算上限<el-input
            v-model="form.max"
            inputmode="decimal"
            placeholder="必填，单位元"
        /></label>
        <label
          >需要数量<el-input-number
            v-model="form.quantity"
            :min="1"
            :max="99"
            :precision="0"
        /></label>
      </template>
    </div>
    <label v-if="swap"
      >我的交换商品（一换一）<el-select
        v-model="form.offered"
        no-data-text="请先上架可交换商品"
        ><el-option
          v-for="p in items"
          :key="p.id"
          :value="p.id"
          :label="p.title" /></el-select
    ></label>
    <label
      >具体要求<el-input
        v-model="form.details"
        type="textarea"
        maxlength="1200"
        :rows="3"
        show-word-limit
    /></label>
    <label
      >参考图（选填，2 MB 以内）<input
        type="file"
        accept="image/jpeg,image/png,image/webp"
        @change="file"
    /></label>
    <el-checkbox v-if="d?.hasPhoto && !photo" v-model="form.removePhoto"
      >移除原参考图</el-checkbox
    >
    <p v-if="error" class="deal-error">{{ error }}</p>
    <el-button type="primary" :loading="busy" @click="save">保存草稿</el-button>
  </div>
</template>
