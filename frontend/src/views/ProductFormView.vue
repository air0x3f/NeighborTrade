<script setup lang="ts">
import ListingHelp from "../components/ListingHelp.vue";
import { activeIntent } from "../core/intent";
import { ref, reactive, onMounted, onBeforeUnmount } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { api } from "../core/api";
import { conditions, errorText } from "../core/display";
import { regions, regionName } from "../core/regions";
import type { Category, Product } from "../core/models";
const route = useRoute(),
  router = useRouter(),
  initializing = ref(true),
  ready = ref(false),
  busy = ref(false),
  error = ref(""),
  categories = ref<Category[]>([]),
  area = ref<string[]>([]),
  version = ref<string | undefined>();
const spaces = ref<any[]>([]);
onMounted(async () => {
  try {
    for (let page = 0; ; page++) {
      const list = await api<any[]>("/api/spaces?mine=true&page=" + page);
      spaces.value.push(...list.slice(0, 20));
      if (list.length < 21) break;
    }
  } catch (e) {
    error.value = errorText(e);
  }
});
const form = reactive({
  spaceId: String(route.query.space || ""),
  membersOnly: false,
  graduationUntil: "" as string | null,
  title: "",
  description: "",
  categoryId: "",
  price: 0,
  deliveryMode: "ANY",
  negotiable: false,
  bundleOffer: false,
  minOffer: "",
  offerNote: "",
  intentType: "SALE",
  exchangeTerms: "",
  conditionCode: "GOOD",
  defects: "",
  usageDescription: "",
  repairHistory: "",
  locationText: "",
});
function flatten(items: Category[], prefix = ""): Category[] {
  return items.flatMap((c) => [
    { ...c, name: prefix + c.name },
    ...flatten(c.children || [], prefix + "　"),
  ]);
}
async function initialize() {
  initializing.value = true;
  error.value = "";
  try {
    categories.value = flatten(await api<Category[]>("/api/categories/tree"));
    if (route.params.id || route.query.copy) {
      const p = await api<Product>(
        "/api/my/products/" + (route.params.id || route.query.copy),
      );
      Object.assign(form, {
        title: p.title,
        description: p.description,
        categoryId: p.category?.id,
        price: p.price,
        spaceId: String(p.pricing?.spaceId || ""),
        membersOnly: !!p.pricing?.membersOnly,
        graduationUntil: p.pricing?.graduationUntil || "",
        deliveryMode: p.pricing?.deliveryMode || "",
        negotiable: !!p.pricing?.negotiable,
        bundleOffer: !!p.pricing?.bundleOffer,
        minOffer: String(p.pricing?.minOffer ?? ""),
        offerNote: p.pricing?.offerNote || "",
        intentType: p.intentType || "SALE",
        exchangeTerms: p.exchangeTerms || "",
        conditionCode: p.conditionCode,
        defects: p.defects || "",
        usageDescription: p.usageDescription || "",
        repairHistory: p.repairHistory || "",
        locationText: p.locationText,
      });
      area.value = [p.provinceCode!, p.cityCode!, p.districtCode!];
      version.value = route.params.id ? p.updatedAt : undefined;
      if (!route.params.id)
        ElMessage.info(
          "已复制文字资料。保存后将创建新物品，请核对并重新上传图片；原交易历史保留。",
        );
    }
    ready.value = true;
  } catch (e) {
    error.value = errorText(e);
  } finally {
    initializing.value = false;
  }
}
async function refreshCatalog() {
  if (initializing.value) return;
  try {
    const fresh = flatten(await api<Category[]>("/api/categories/tree"));
    if (JSON.stringify(fresh) !== JSON.stringify(categories.value))
      categories.value = fresh;
  } catch {
    ElMessage.warning("分类更新失败，请刷新后核对分类");
  }
}
onMounted(() => window.addEventListener("focus", refreshCatalog));
onBeforeUnmount(() => window.removeEventListener("focus", refreshCatalog));
onMounted(initialize);
async function save() {
  if (busy.value || !ready.value) return;
  error.value = "";
  if (
    !form.title.trim() ||
    !form.description.trim() ||
    !form.categoryId ||
    area.value.length !== 3
  ) {
    error.value = "请填写标题、物品描述、分类和所在地区";
    return;
  }
  busy.value = true;
  try {
    const body = {
      ...form,
      spaceId: form.spaceId || 0,
      membersOnly: !!form.spaceId && form.membersOnly,
      graduationUntil:
        form.spaceId && form.graduationUntil
          ? new Date(form.graduationUntil).toISOString()
          : null,
      deliveryMode: form.deliveryMode || undefined,
      negotiable: form.intentType === "SALE" && form.negotiable,
      bundleOffer:
        form.intentType === "SALE" && form.negotiable && form.bundleOffer,
      offerNote:
        form.intentType === "SALE" && form.negotiable ? form.offerNote : null,
      minOffer:
        form.intentType === "SALE" && form.negotiable && form.minOffer
          ? form.minOffer
          : null,
      ...activeIntent(form.intentType, form.price, form.exchangeTerms),
      provinceCode: area.value[0],
      cityCode: area.value[1],
      districtCode: area.value[2],
      locationText: form.locationText.trim() || regionName(area.value),
      expectedUpdatedAt: version.value,
    };
    const p = await api<Product>(
      route.params.id ? "/api/products/" + route.params.id : "/api/products",
      route.params.id ? "PUT" : "POST",
      body,
    );
    ElMessage.success("资料已保存，请继续管理图片和提交审核");
    await router.replace("/manage/" + p.id);
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="page-heading">
    <div>
      <span class="eyebrow">认真描述，更好交接</span>
      <h1>{{ route.params.id ? "编辑物品资料" : "发布一件闲置" }}</h1>
      <p>先保存资料，再上传图片并提交审核。审核通过后由你决定上架。</p>
    </div>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <el-skeleton v-if="initializing" :rows="6" animated />
  <el-button v-else-if="!ready" @click="initialize">重新加载资料</el-button>
  <div v-else class="panel form-panel">
    <ListingHelp :form="form" :categories="categories" :busy="busy" />
    <el-form :disabled="busy" label-position="top" @submit.prevent="save"
      ><div class="form-grid">
        <el-form-item label="物品名称" required class="span-2"
          ><el-input
            v-model="form.title"
            maxlength="200"
            show-word-limit
            placeholder="如：保存良好的阅读台灯" /></el-form-item
        ><el-form-item label="分类" required
          ><el-select
            v-model="form.categoryId"
            placeholder="选择分类"
            filterable
            ><el-option
              v-for="c in categories"
              :key="c.id"
              :value="c.id"
              :label="c.name" /></el-select></el-form-item
        ><el-form-item label="成色" required
          ><el-select v-model="form.conditionCode"
            ><el-option
              v-for="(label, value) in conditions"
              :key="value"
              :label="label"
              :value="value" /></el-select></el-form-item
        ><el-form-item label="关联社区"
          ><el-select v-model="form.spaceId" clearable placeholder="不关联社区"
            ><el-option
              v-for="s in spaces"
              :key="s.id"
              :label="s.name"
              :value="String(s.id)" /></el-select
          ><RouterLink to="/spaces">我的社区</RouterLink></el-form-item
        >
        <el-form-item v-if="form.spaceId" label="展示范围"
          ><el-checkbox v-model="form.membersOnly">仅社区成员可见</el-checkbox
          ><el-date-picker
            v-model="form.graduationUntil"
            type="datetime"
            placeholder="毕业季截止时间（90 天内可选）"
        /></el-form-item>
        <el-form-item label="交付方式">
          <el-select v-model="form.deliveryMode" placeholder="待双方确认">
            <el-option label="仅当面交接" value="MEET" /><el-option
              label="仅自行邮寄"
              value="MAIL" /><el-option label="两者皆可" value="ANY"
          /></el-select>
          <small
            >地点和邮费另行约定，公开描述请勿填写地址或联系方式。</small
          > </el-form-item
        ><el-form-item label="交易意向" required
          ><el-select
            v-model="form.intentType"
            @change="form.intentType === 'GIFT' && (form.price = 0)"
            ><el-option label="出售" value="SALE" /><el-option
              label="赠送"
              value="GIFT" /><el-option
              label="交换"
              value="EXCHANGE" /></el-select></el-form-item
        ><el-form-item
          v-if="form.intentType === 'EXCHANGE'"
          label="交换条件"
          required
          ><el-input
            v-model="form.exchangeTerms"
            type="textarea"
            maxlength="2000"
            show-word-limit /></el-form-item
        ><el-form-item
          :label="
            form.intentType === 'EXCHANGE' ? '参考价（元）' : '标价（元）'
          "
          required
          ><el-input-number
            v-model="form.price"
            :disabled="form.intentType === 'GIFT'"
            :min="0"
            :max="99999999.99"
            :precision="2"
            :controls="false"
        /></el-form-item>
        <div v-if="form.intentType === 'SALE'" class="deal-band">
          <label
            >接受议价
            <el-switch v-model="form.negotiable" aria-label="接受议价"
          /></label>
          <template v-if="form.negotiable">
            <el-form-item label="最低接受价（仅本人可见）"
              ><el-input
                v-model="form.minOffer"
                inputmode="decimal"
                placeholder="可不填写"
            /></el-form-item>
            <el-form-item label="公开报价说明"
              ><el-input
                v-model="form.offerNote"
                maxlength="240"
                placeholder="请勿填写底价或联系方式"
            /></el-form-item>
            <el-checkbox v-model="form.bundleOffer"
              >允许组合优惠</el-checkbox
            > </template
          ><span v-else class="deal-caption">　一口价</span>
        </div>
        <el-form-item label="所在地区" required
          ><el-cascader
            v-model="area"
            :options="regions"
            filterable
            placeholder="选择省 / 市 / 区县" /></el-form-item
        ><el-form-item label="简要位置" class="span-2"
          ><el-input
            v-model="form.locationText"
            maxlength="255"
            placeholder="可只填写区县或附近地标，勿填写具体门牌"
          />
          <p class="field-hint">
            此位置公开展示，具体交接地址请在交易约定中协商。
          </p></el-form-item
        ><el-form-item label="物品描述" required class="span-2"
          ><el-input
            v-model="form.description"
            type="textarea"
            :rows="5"
            maxlength="10000"
            show-word-limit
            placeholder="介绍物品特点、使用情况和配件" /></el-form-item
        ><el-form-item label="瑕疵说明"
          ><el-input
            v-model="form.defects"
            type="textarea"
            :rows="3"
            maxlength="5000"
            placeholder="如有划痕、缺件等，请如实说明" /></el-form-item
        ><el-form-item label="使用情况"
          ><el-input
            v-model="form.usageDescription"
            type="textarea"
            :rows="3"
            maxlength="5000" /></el-form-item
        ><el-form-item label="维修记录" class="span-2"
          ><el-input
            v-model="form.repairHistory"
            type="textarea"
            :rows="2"
            maxlength="5000"
            placeholder="没有可留空"
        /></el-form-item>
      </div>
      <div class="form-actions">
        <el-button @click="router.back()">取消</el-button
        ><el-button type="primary" native-type="submit" :loading="busy"
          >保存资料，继续管理</el-button
        >
      </div></el-form
    >
  </div>
</template>
