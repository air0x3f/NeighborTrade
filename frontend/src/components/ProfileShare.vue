<script setup lang="ts">
import { ref } from "vue";
import { ElMessage } from "element-plus";
import { api } from "../core/api";
import { profileLink, shareText, type Profile } from "../core/community";
const props = defineProps<{ id: string }>(),
  url = profileLink(location.origin, props.id),
  open = ref(false),
  qr = ref(""),
  card = ref(""),
  busy = ref(false),
  native = !!navigator.share;
async function prepare() {
  busy.value = true;
  try {
    const user = (await api<Profile>("/api/people/" + props.id)).user;
    const code = await import("qrcode");
    qr.value = await code.toDataURL(url, { width: 360, margin: 4 });
    const image = new Image();
    image.src = qr.value;
    await image.decode();
    const canvas = document.createElement("canvas");
    canvas.width = 600;
    canvas.height = 660;
    const g = canvas.getContext("2d")!;
    g.fillStyle = "#e9f3ea";
    g.fillRect(0, 0, 600, 660);
    g.fillStyle = "#14533d";
    g.textAlign = "center";
    g.font = "bold 32px sans-serif";
    g.fillText("邻里易物 · NeighborTrade", 300, 78);
    g.font = "24px sans-serif";
    g.fillText(
      shareText(
        Array.from(user.displayName).slice(0, 16).join(""),
        user.listed,
      ),
      300,
      150,
      534,
    );
    g.drawImage(image, 120, 205);
    g.fillText("扫码访问公开主页", 300, 610);
    card.value = canvas.toDataURL();
    open.value = true;
  } catch {
    ElMessage.error("分享卡片生成失败，请重试");
  } finally {
    busy.value = false;
  }
}
async function copy() {
  try {
    await navigator.clipboard.writeText(url);
    ElMessage.success("主页链接已复制");
  } catch {
    ElMessage.warning("请手动复制链接");
  }
}
async function share() {
  try {
    await navigator.share({ url, title: "邻里易物 · 公开主页" });
  } catch (e) {
    if ((e as Error).name !== "AbortError") ElMessage.warning("请改用复制链接");
  }
}
</script>
<template>
  <el-button round :loading="busy" @click="prepare">分享主页</el-button>
  <el-dialog
    v-model="open"
    width="min(92vw,480px)"
    title="分享公开主页"
    append-to-body
  >
    <img style="width: 100%" :src="card" alt="主页分享卡片" /><el-input
      :model-value="url"
      readonly
      aria-label="主页链接"
    />
    <div class="nt-line">
      <el-button @click="copy">复制链接</el-button
      ><a :href="qr" download="主页二维码.png">下载二维码</a
      ><a :href="card" download="主页卡片.png">下载卡片</a
      ><el-button v-if="native" @click="share">系统分享</el-button>
    </div>
    <small
      >下载的卡片保留生成时的昵称和在售数。访问链接按当前隐私设置展示。</small
    ></el-dialog
  >
</template>
