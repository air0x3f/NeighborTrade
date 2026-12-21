<script setup lang="ts">
import { computed, ref } from "vue";
import { ElMessage } from "element-plus";
import { api } from "../core/api";
import type { Product } from "../core/models";
import { conditions, tradePrice, errorText } from "../core/display";
import { publicLink } from "../core/engagement";
const props = defineProps<{ product: Product }>();
const link = computed(() => publicLink(location.origin, props.product.id));
const open = ref(false),
  busy = ref(false),
  error = ref(""),
  qr = ref(""),
  card = ref("");
const native = typeof navigator.share === "function";
const publicTitle = ref("");
function safeText(value: string) {
  return value.replace(
    /[\w.+-]+@[\w.-]+|\d[\d -]{6,}\d|(?:微信|电话|联系|地址|QQ|vx).*/gi,
    "…",
  );
}
async function prepare() {
  if (busy.value) return;
  open.value = true;
  busy.value = true;
  error.value = "";
  qr.value = "";
  card.value = "";
  try {
    const p = await api<Product>("/api/products/" + props.product.id);
    publicTitle.value = p.pricing?.membersOnly
      ? "社区成员闲置"
      : safeText(p.title);
    const code = await import("qrcode");
    qr.value = await code.toDataURL(link.value, {
      width: 480,
      margin: 4,
      errorCorrectionLevel: "M",
    });
    if (p.pricing?.membersOnly) return;
    const canvas = document.createElement("canvas");
    canvas.width = 800;
    canvas.height = 1000;
    const ctx = canvas.getContext("2d")!;
    await document.fonts.ready;
    ctx.fillStyle = "#f6f8f4";
    ctx.fillRect(0, 0, 800, 1000);
    ctx.fillStyle = "#21523b";
    ctx.font = "bold 32px sans-serif";
    ctx.fillText("邻里易物   NeighborTrade", 42, 63);
    const src = (p.images?.find((i) => i.cover) ?? p.images?.[0])?.imageUrl;
    if (!src || !/^\/api\/products\/\d+\/images\/\d+$/.test(src))
      throw Error("封面暂不可用");
    const img = new Image();
    img.src = src;
    await img.decode();
    const scale = Math.min(716 / img.width, 536 / img.height),
      w = img.width * scale,
      h = img.height * scale;
    ctx.drawImage(img, (800 - w) / 2, 100 + (536 - h) / 2, w, h);
    ctx.font = "bold 36px sans-serif";
    ctx.fillStyle = "#1b3428";
    const chars = Array.from(publicTitle.value);
    for (let row = 0; row < 2; row++)
      ctx.fillText(
        chars.slice(row * 14, row * 14 + 14).join("") +
          (row === 1 && chars.length > 28 ? "…" : ""),
        42,
        722 + row * 48,
        460,
      );
    ctx.font = "bold 42px sans-serif";
    ctx.fillStyle = "#216243";
    ctx.fillText(tradePrice(p.price, p.intentType), 42, 853, 450);
    ctx.font = "26px sans-serif";
    ctx.fillText(conditions[p.conditionCode], 42, 925, 450);
    const image = new Image();
    image.src = qr.value;
    await image.decode();
    ctx.drawImage(image, 520, 702, 240, 240);
    card.value = canvas.toDataURL("image/png");
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
async function share(copy: boolean) {
  try {
    if (copy) {
      await navigator.clipboard.writeText(link.value);
      ElMessage.success("已复制公开链接");
    } else await navigator.share({ title: publicTitle.value, url: link.value });
  } catch (e) {
    if ((e as Error).name !== "AbortError")
      ElMessage.warning("浏览器未允许操作，请手动复制下方链接");
  }
}
</script>
<template>
  <el-button round @click="prepare">分享商品</el-button>
  <el-dialog
    v-model="open"
    title="分享商品"
    width="min(92vw,460px)"
    append-to-body
    align-center
  >
    <section v-loading="busy" class="share">
      <el-alert
        v-if="error"
        :title="error"
        type="warning"
        :closable="false"
      /><el-button v-if="error" @click="prepare">重新生成</el-button>
      <template v-if="qr">
        <p v-if="product.pricing?.membersOnly">
          仅分享链接，接收方仍须具备社区访问资格。
        </p>
        <img :src="card || qr" :alt="card ? '商品分享卡片' : '商品二维码'" />
        <el-input :model-value="link" readonly aria-label="商品公开链接" />
        <div class="links">
          <el-button type="primary" @click="share(true)">复制链接</el-button>
          <el-button v-if="native" @click="share(false)">系统分享</el-button>
          <a :href="qr" download="NeighborTrade-二维码.png">下载二维码</a>
          <a v-if="card" :href="card" download="NeighborTrade-商品卡片.png"
            >下载卡片</a
          >
        </div>
      </template>
    </section></el-dialog
  >
</template>
<style scoped>
.share {
  min-height: 100px;
  max-height: 72vh;
  overflow: auto;
  text-align: center;
}
.share img {
  display: block;
  max-width: 100%;
  max-height: 48vh;
  margin: 0 auto 14px;
}
.links {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  padding: 14px 0;
  color: #245f42;
}
.links a {
  text-decoration: underline;
}
</style>
