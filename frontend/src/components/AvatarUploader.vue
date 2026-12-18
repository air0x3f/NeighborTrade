<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, watch, nextTick } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, query } from "../core/api";
import { cropBox } from "../core/community";
import { lookup } from "../core/identities";
import { auth } from "../core/auth";
import type { Page } from "../core/models";
import { date, errorText } from "../core/display";
import AvatarPreview from "./AvatarPreview.vue";
interface Version {
  id: string;
  state: string;
  reason?: string;
  createdAt: string;
}
const versions = ref<Page<Version>>(),
  page = ref(1),
  canvas = ref<HTMLCanvasElement>(),
  busy = ref(false),
  error = ref(""),
  zoom = ref(1),
  x = ref(0),
  y = ref(0),
  open = ref(false);
const states: Record<string, string> = {
  PENDING: "待审核",
  REJECTED: "未通过",
  APPROVED: "当前头像",
  REMOVED: "已移除",
  REPLACED: "已替换",
};
let image: ImageBitmap | undefined;
function close() {
  image?.close();
  image = undefined;
}
onBeforeUnmount(close);
async function load() {
  error.value = "";
  try {
    versions.value = await api(
      "/api/my/avatars" + query({ page: page.value - 1, size: 4 }),
    );
    if (auth.user) lookup(auth.user.id);
  } catch (e) {
    error.value = errorText(e);
  }
}
onMounted(load);
function draw() {
  if (!image || !canvas.value) return;
  const { size, left, top } = cropBox(
    image.width,
    image.height,
    zoom.value,
    x.value,
    y.value,
  );
  const ctx = canvas.value.getContext("2d")!;
  ctx.clearRect(0, 0, 480, 480);
  ctx.drawImage(image, left, top, size, size, 0, 0, 480, 480);
}
watch([x, y, zoom], draw);
async function choose(e: Event) {
  const input = e.target as HTMLInputElement,
    file = input.files?.[0];
  input.value = "";
  if (!file) return;
  if (
    file.size > 4194304 ||
    !(
      (file.type === "image/png" && /\.png$/i.test(file.name)) ||
      (file.type === "image/jpeg" && /\.jpe?g$/i.test(file.name))
    )
  )
    return ElMessage.warning("请选择 4 MB 以内的 PNG 或 JPEG 图片");
  busy.value = true;
  try {
    image = await createImageBitmap(file);
    if (
      image.width > 4096 ||
      image.height > 4096 ||
      image.width * image.height > 12000000
    ) {
      close();
      return ElMessage.warning("图片分辨率过高");
    }
    zoom.value = 1;
    x.value = y.value = 0;
    open.value = true;
    await nextTick();
    draw();
  } catch {
    ElMessage.error("无法解码图片");
  } finally {
    busy.value = false;
  }
}
async function send(remove = false) {
  if (busy.value) return;
  if (
    remove &&
    !(await ElMessageBox.confirm(
      "当前头像与待审核头像将同时移除。",
      "恢复默认头像",
    ).catch(() => false))
  )
    return;
  busy.value = true;
  try {
    let form: FormData | undefined;
    if (!remove) {
      const blob = await new Promise<Blob | null>((resolve) =>
        canvas.value!.toBlob(resolve, "image/png"),
      );
      if (!blob) throw new Error();
      form = new FormData();
      form.append("file", blob, "portrait.png");
    }
    await api("/api/my/avatars", remove ? "DELETE" : "POST", form);
    open.value = false;
    page.value = 1;
    await load();
    ElMessage.success(remove ? "已恢复默认头像" : "头像已提交审核");
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="nt-stack">
    <div class="nt-line">
      <label class="nt-file"
        >选择头像<input
          type="file"
          :disabled="busy"
          accept="image/jpeg,image/png"
          @change="choose"
      /></label>
      <el-button :disabled="busy" @click="send(true)">恢复默认头像</el-button
      ><el-button link @click="load">刷新审核记录</el-button>
    </div>
    <small
      >PNG 或 JPEG，最大 4 MB、1200 万像素，单边不超过
      4096。审核通过前继续展示原头像。</small
    >
    <el-alert v-if="error" :title="error" type="error" />
    <div class="nt-line" v-for="v in versions?.content" :key="v.id">
      <AvatarPreview
        v-if="v.state === 'PENDING' && auth.user"
        :owner="auth.user.id"
        :id="v.id"
      /><el-tag>{{ states[v.state] }}</el-tag
      >{{ date(v.createdAt) }} {{ v.reason }}
    </div>
    <el-pagination
      v-if="versions && versions.totalPages > 1"
      layout="prev,next"
      :page-size="4"
      :total="versions.totalElements"
      v-model:current-page="page"
      @current-change="load"
    />
    <el-dialog
      v-model="open"
      title="裁剪头像"
      width="min(92vw,440px)"
      @opened="draw"
      @closed="close"
      :close-on-click-modal="false"
    >
      <canvas
        width="480"
        height="480"
        ref="canvas"
        class="nt-crop"
        aria-label="圆形头像预览"
      />
      缩放<el-slider
        v-model="zoom"
        :min="1"
        :max="4"
        :step="0.05"
        aria-label="缩放"
      />
      水平位置<el-slider v-model="x" :min="-100" aria-label="水平位置" />
      垂直位置<el-slider v-model="y" :min="-100" aria-label="垂直位置" />
      <template #footer
        ><el-button @click="open = false">取消</el-button
        ><el-button type="primary" :loading="busy" @click="send()"
          >提交审核</el-button
        ></template
      >
    </el-dialog>
  </div>
</template>
