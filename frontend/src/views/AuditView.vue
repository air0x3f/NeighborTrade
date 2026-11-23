<script setup lang="ts">
import { ref, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, query } from "../core/api";
import { money, date, errorText, conditions } from "../core/display";
import type { Product, Page, Photo, AuditRecord } from "../core/models";
import SecureImage from "../components/SecureImage.vue";
const route = useRoute(),
  router = useRouter(),
  page = ref(1),
  total = ref(0),
  items = ref<
    (Product & {
      submittedAt: string;
      imageCount: number;
      sellerDisplayName: string;
    })[]
  >([]),
  detail = ref<
    | (Product & {
        submittedAt: string;
        images: Photo[];
        history: AuditRecord[];
      })
    | null
  >(null),
  loading = ref(false),
  busy = ref(false),
  error = ref("");
async function load() {
  loading.value = true;
  error.value = "";
  try {
    if (route.params.id)
      detail.value = await api("/api/auditor/products/" + route.params.id);
    else {
      const r = await api<Page<(typeof items.value)[number]>>(
        "/api/auditor/products/pending" +
          query({ page: page.value - 1, size: 15, sort: "oldest" }),
      );
      items.value = r.content;
      total.value = r.totalElements;
    }
  } catch (e) {
    error.value = errorText(e);
  } finally {
    loading.value = false;
  }
}
async function decide(approve: boolean) {
  if (!detail.value || busy.value) return;
  try {
    const { value } = await ElMessageBox.prompt(
      approve
        ? "请确认物品描述与图片符合发布要求。可填写审核备注。"
        : "请填写明确的拒绝原因，方便发布者修改。",
      approve ? "通过商品审核" : "拒绝商品审核",
      {
        confirmButtonText: approve ? "确认通过" : "确认拒绝",
        cancelButtonText: "返回",
        inputType: "textarea",
        inputValidator: (v) => approve || !!v?.trim() || "请填写拒绝原因",
        inputPattern: /^[\s\S]{0,1000}$/,
        inputErrorMessage: "最多 1000 字",
      },
    );
    busy.value = true;
    await api(
      "/api/auditor/products/" +
        detail.value.id +
        (approve ? "/approve" : "/reject"),
      "POST",
      approve ? { note: value || null } : { reason: value },
    );
    ElMessage.success("审核结果已保存");
    await router.push("/audit");
    if (!route.params.id) await load();
  } catch (e) {
    if (e !== "cancel" && e !== "close") error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
onMounted(load);
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">审核工作台</span>
    <h1>{{ route.params.id ? "商品审核详情" : "待审核商品" }}</h1>
    <p>核对真实描述和图片后作出决定。审核通过后由发布者自行上架。</p>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false" />
  <div v-loading="loading">
    <template v-if="detail"
      ><RouterLink to="/audit" class="quiet-link">返回待审核列表</RouterLink>
      <section class="panel section-gap">
        <div class="row-between">
          <h2>{{ detail.title }}</h2>
          <strong class="price">¥{{ money(detail.price) }}</strong>
        </div>
        <p class="muted">
          {{ detail.category?.name || detail.categoryName }} ·
          {{ conditions[detail.conditionCode] }} · {{ detail.locationText }}
        </p>
        <div class="snapshot-images">
          <SecureImage
            v-for="p in detail.images"
            :key="p.id"
            :src="p.previewUrl || p.imageUrl"
            private
            :alt="detail.title"
          />
        </div>
        <h3>物品描述</h3>
        <p class="prose">{{ detail.description }}</p>
        <h3>瑕疵、使用与维修</h3>
        <p class="prose">{{ detail.defects || "未填写瑕疵说明" }}</p>
        <p class="prose">{{ detail.usageDescription || "未填写使用说明" }}</p>
        <p class="prose">{{ detail.repairHistory || "未填写维修记录" }}</p>
        <div v-if="detail.submitted" class="button-row">
          <el-button type="primary" :loading="busy" @click="decide(true)"
            >通过审核</el-button
          ><el-button type="danger" plain :loading="busy" @click="decide(false)"
            >拒绝并说明原因</el-button
          >
        </div>
        <el-alert
          v-else
          title="该商品已不在待审核队列"
          type="info"
          :closable="false"
        />
      </section>
      <section v-if="detail.history?.length" class="panel section-gap">
        <h2>审核历史</h2>
        <article v-for="h in detail.history" :key="h.id" class="review-row">
          <strong
            >{{ h.decision === "APPROVED" ? "通过" : "拒绝" }} ·
            {{ h.auditorDisplayName }}</strong
          >
          <p>{{ h.note || "无备注" }}</p>
          <small>{{ date(h.decidedAt) }}</small>
        </article>
      </section></template
    >
    <section v-else-if="!route.params.id" class="panel">
      <article v-for="p in items" :key="p.id" class="audit-row">
        <SecureImage :src="p.coverPreviewUrl" private :alt="p.title" />
        <div class="grow">
          <h3>{{ p.title }}</h3>
          <p>
            {{ p.categoryName }} · ¥{{ money(p.price) }} ·
            {{ p.imageCount }} 张图片
          </p>
          <small class="muted"
            >{{ p.sellerDisplayName }} · {{ date(p.submittedAt) }} 提交</small
          >
        </div>
        <RouterLink :to="'/audit/' + p.id" class="button-link small"
          >查看并审核</RouterLink
        >
      </article>
      <el-empty
        v-if="!loading && !items.length"
        description="当前没有待审核商品"
      />
    </section>
  </div>
  <el-pagination
    prev-text="上一页"
    next-text="下一页"
    v-if="!route.params.id && total > 15"
    v-model:current-page="page"
    :total="total"
    :page-size="15"
    layout="prev,pager,next,total"
    @current-change="load"
  />
</template>
