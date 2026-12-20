<script setup lang="ts">
import { deliveryLabel } from "../core/delivery";
import { ref, computed, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { imageUpload } from "../core/upload";
import { api, ApiError } from "../core/api";
import {
  money,
  conditions,
  errorText,
  date,
  intentLabel,
} from "../core/display";
import type { Product, Photo, AuditHistory } from "../core/models";
import SecureImage from "../components/SecureImage.vue";
import StateTag from "../components/StateTag.vue";
const route = useRoute(),
  router = useRouter(),
  p = ref<Product | null>(null),
  images = ref<Photo[]>([]),
  history = ref<AuditHistory | null>(null),
  busy = ref(false),
  error = ref("");
const base = "/api/my/products/" + route.params.id;
const editable = computed(
  () =>
    !!p.value &&
    !["LISTED", "SOLD"].includes(p.value.listingStatus || "") &&
    p.value.availability === "FREE" &&
    !history.value?.submitted,
);
async function load() {
  try {
    [p.value, images.value, history.value] = await Promise.all([
      api<Product>(base),
      api<Photo[]>(base + "/images"),
      api<AuditHistory>(base + "/audit-history"),
    ]);
    error.value = "";
  } catch (e) {
    error.value = errorText(e);
  }
}
async function action(kind: string) {
  if (busy.value) return;
  try {
    await ElMessageBox.confirm(
      kind === "submit-audit"
        ? "提交后资料与图片将暂时锁定，等待审核。"
        : kind === "list"
          ? "上架后，符合条件的用户即可预约。"
          : "商品将从大厅下架，历史记录保留。",
      kind === "submit-audit"
        ? "提交审核"
        : kind === "list"
          ? "上架物品"
          : "下架物品",
      { confirmButtonText: "确认", cancelButtonText: "取消" },
    );
    busy.value = true;
    await api(base + "/" + kind, "POST");
    ElMessage.success("操作成功");
    await load();
  } catch (e) {
    if (e !== "cancel" && e !== "close") ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
const retryUpload = ref<ReturnType<typeof imageUpload>>();
async function upload(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file || busy.value) return;
  try {
    retryUpload.value = imageUpload(base, file);
    await sendImage();
  } catch (e) {
    ElMessage.error(errorText(e));
  }
}
async function sendImage() {
  if (!retryUpload.value || busy.value) return;
  busy.value = true;
  try {
    await retryUpload.value();
    retryUpload.value = undefined;
    ElMessage.success("图片已上传");
    await load();
  } catch (e) {
    if (!(e instanceof ApiError && ["TIMEOUT", "NETWORK"].includes(e.code)))
      retryUpload.value = undefined;
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
async function imageAction(photo: Photo, kind: string, index: number) {
  if (busy.value) return;
  try {
    if (kind === "delete")
      await ElMessageBox.confirm("删除这张图片？", "删除图片", {
        confirmButtonText: "删除",
        cancelButtonText: "取消",
        type: "warning",
      });
    busy.value = true;
    if (kind === "cover")
      await api(base + "/images/" + photo.id + "/cover", "PUT");
    else if (kind === "delete")
      await api(base + "/images/" + photo.id, "DELETE");
    else {
      const ids = images.value.map((i) => i.id);
      [ids[index - 1], ids[index]] = [ids[index]!, ids[index - 1]!];
      await api(base + "/images/order", "PUT", { imageIds: ids });
    }
    await load();
  } catch (e) {
    if (e !== "cancel" && e !== "close") ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
onMounted(load);
</script>
<template>
  <RouterLink
    v-if="p?.listingStatus === 'SOLD'"
    :to="'/publish?copy=' + p.id"
    class="button-link"
    >复制资料，重新发布为新物品</RouterLink
  >
  <RouterLink to="/my/products" class="back-link">返回我的发布</RouterLink
  ><el-alert
    v-if="error"
    :title="error"
    type="error"
    :closable="false"
  /><template v-if="p"
    ><div class="page-heading">
      <div>
        <span class="eyebrow">管理物品</span>
        <h1>{{ p.title }}</h1>
        <div v-if="p.intentType === 'SALE'" class="deal-caption">
          <span class="deal-caption"
            >交付 ·
            {{ deliveryLabel(p.pricing?.deliveryMode) }}，地点和邮费另议。</span
          >
          {{ p.pricing?.negotiable ? "支持议价" : "一口价" }}
          {{ p.pricing?.bundleOffer ? " · 允许组合优惠" : "" }}
          {{ p.pricing?.minOffer ? " · 私人底价 ¥" + p.pricing.minOffer : "" }}
        </div>
        <RouterLink
          :to="'/negotiations?tab=received&product=' + p.id"
          class="deal-link"
          >商品报价和价格历史</RouterLink
        >
        <div class="tag-row">
          <StateTag :value="p.listingStatus" /><StateTag
            :value="p.auditStatus"
          /><span class="muted"
            >¥{{ money(p.price) }} · {{ conditions[p.conditionCode] }}</span
          >
        </div>
      </div>
      <div class="action-row">
        <el-button v-if="editable" @click="router.push('/publish/' + p!.id)"
          >编辑资料</el-button
        ><el-button
          v-if="editable && images.length && p.auditStatus !== 'APPROVED'"
          type="primary"
          :loading="busy"
          @click="action('submit-audit')"
          >提交审核</el-button
        ><el-button
          v-if="
            p.auditStatus === 'APPROVED' &&
            ['DRAFT', 'DELISTED'].includes(p.listingStatus || '') &&
            p.availability === 'FREE'
          "
          type="primary"
          :loading="busy"
          @click="action('list')"
          >上架物品</el-button
        ><el-button
          v-if="p.listingStatus === 'LISTED' && p.availability === 'FREE'"
          :loading="busy"
          @click="action('delist')"
          >下架物品</el-button
        >
      </div>
    </div>
    <el-alert
      v-if="history?.submitted"
      title="商品已提交审核，请等待审核员处理。"
      type="info"
      :closable="false" /><el-alert
      v-if="p.availability === 'RESERVED'"
      title="商品有有效预约，资料、图片和上下架暂不可修改。请在交易页处理预约。"
      type="warning"
      :closable="false" />
    <div class="panel section-gap">
      <div class="section-heading compact">
        <div>
          <h2>商品图片</h2>
          <p>JPEG / PNG，每张最多10MB，最多9张。第一张图片将作为初始封面。</p>
        </div>
        <label
          v-if="editable && images.length < 9"
          class="button-link small"
          :class="{ disabled: busy }"
          >上传图片<input
            class="visually-hidden"
            type="file"
            accept="image/jpeg,image/png"
            :disabled="busy"
            @change="upload"
        /></label>
      </div>
      <div
        v-if="retryUpload && !busy && editable"
        class="button-row"
        role="status"
      >
        上次上传结果未确认。重试原图会沿用同一次上传编号。
        <el-button @click="sendImage">重试原图</el-button>
        <el-button text @click="retryUpload = undefined">放弃重试</el-button>
      </div>
      <div class="image-management">
        <div
          v-for="(image, index) in images"
          :key="image.id"
          class="managed-photo"
        >
          <SecureImage :src="image.previewUrl" private :alt="p.title" /><span
            v-if="image.cover"
            class="photo-cover"
            >封面</span
          >
          <div v-if="editable" class="photo-actions">
            <el-button
              size="small"
              :disabled="image.cover || busy"
              @click="imageAction(image, 'cover', index)"
              >设封面</el-button
            ><el-button
              size="small"
              :disabled="index === 0 || busy"
              @click="imageAction(image, 'up', index)"
              >前移</el-button
            ><el-button
              size="small"
              text
              type="danger"
              :disabled="busy"
              @click="imageAction(image, 'delete', index)"
              >删除</el-button
            >
          </div>
        </div>
      </div>
      <el-empty
        v-if="!images.length"
        description="先上传能看清物品状态的照片，再提交审核"
      />
    </div>
    <div class="two-column section-gap">
      <section class="panel">
        <h2>物品资料</h2>
        <p class="prose">{{ p.description }}</p>
        <dl class="detail-facts">
          <dt>交易意向</dt>
          <dd>{{ intentLabel(p.intentType || "SALE") }}</dd>
          <template v-if="p.exchangeTerms"
            ><dt>交换条件</dt>
            <dd>{{ p.exchangeTerms }}</dd></template
          >
          <dt>所在位置</dt>
          <dd>{{ p.locationText }}</dd>
          <dt>瑕疵</dt>
          <dd>{{ p.defects || "未填写" }}</dd>
          <dt>使用情况</dt>
          <dd>{{ p.usageDescription || "未填写" }}</dd>
          <dt>维修</dt>
          <dd>{{ p.repairHistory || "未填写" }}</dd>
        </dl>
      </section>
      <section class="panel">
        <h2>审核记录</h2>
        <div
          v-for="record in history?.history"
          :key="record.id"
          class="history-item"
        >
          <StateTag :value="record.decision" />
          <p>{{ record.note || "无补充说明" }}</p>
          <small
            >{{ record.auditorDisplayName }} ·
            {{ date(record.decidedAt) }}</small
          >
        </div>
        <el-empty
          v-if="!history?.history.length"
          description="暂无审核记录"
          :image-size="60"
        />
      </section></div
  ></template>
</template>
