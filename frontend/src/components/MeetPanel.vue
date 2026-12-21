<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, nextTick } from "vue";
import QRCode from "qrcode";
import { api } from "../core/api";
import { imageCode } from "../core/local";
import { date, errorText } from "../core/display";
const props = defineProps<{
  root: string;
  arrangement: string;
  enabled: boolean;
}>();
const info = ref<any>(),
  issued = ref<any>(),
  preview = ref<any>(),
  busy = ref(false),
  input = ref(""),
  qr = ref(""),
  error = ref(""),
  video = ref<HTMLVideoElement>(),
  camera = ref(false);
const path = "/api/my/meet/" + props.root;
let challenge: string | undefined,
  timer: number,
  scan: number,
  stream: MediaStream | undefined,
  dead = false;
async function load() {
  try {
    info.value = await api(path);
  } catch (e) {
    error.value = errorText(e);
  }
}
onMounted(load);
function stop() {
  camera.value = false;
  clearInterval(scan);
  stream?.getTracks().forEach((t) => t.stop());
}
function reset() {
  preview.value = null;
  challenge = undefined;
  input.value = "";
  stop();
}
function clear() {
  qr.value = "";
  issued.value = null;
  reset();
  clearTimeout(timer);
}
onBeforeUnmount(() => {
  dead = true;
  clear();
});
async function send(action: string) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    const data: any = await api(path, "POST", {
      action,
      arrangement: props.arrangement,
      challenge,
      code: input.value,
    });
    if (dead) return;
    if (data.result === "INVALID") {
      reset();
      error.value = "交接码无效，连续五次错误将暂停核销。";
      return;
    }
    if (action === "ISSUE") {
      clear();
      issued.value = data;
      qr.value = await QRCode.toDataURL(
        "ntmeet:" + data.challenge + ":" + data.code,
        { width: 196 },
      );
      timer = window.setTimeout(
        clear,
        Math.max(0, Date.parse(data.expires) - Date.now()),
      );
    } else if (action === "PREVIEW") {
      preview.value = data;
      challenge = data.challenge;
    } else {
      clear();
      await load();
    }
  } catch (e) {
    error.value = errorText(e);
    reset();
  } finally {
    busy.value = false;
  }
}
function decoded(v: ReturnType<typeof imageCode>) {
  if (!v) {
    error.value = "未识别交接码，可手动输入。";
    return;
  }
  stop();
  challenge = v.challenge;
  input.value = v.code!;
  void send("PREVIEW");
}
async function photo(event: Event) {
  const el = event.target as HTMLInputElement,
    file = el.files?.[0];
  el.value = "";
  if (!file) return;
  try {
    if (file.size > 8000000) throw Error();
    const img = await createImageBitmap(file);
    try {
      decoded(imageCode(img, img.width, img.height));
    } finally {
      img.close();
    }
  } catch {
    error.value = "图片无法读取，请手动输入。";
  }
}
async function start() {
  try {
    camera.value = true;
    await nextTick();
    stream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: "environment" },
    });
    if (dead || !camera.value) {
      stop();
      return;
    }
    video.value!.srcObject = stream;
    scan = window.setInterval(() => {
      const v = video.value;
      if (v?.videoWidth) {
        const result = imageCode(v, v.videoWidth, v.videoHeight);
        if (result) decoded(result);
      }
    }, 450);
  } catch {
    stop();
    error.value = "摄像头不可用，请选择图片或手动输入。";
  }
}
</script>
<template>
  <section class="panel meet">
    <h3>面交核销</h3>
    <p>签到记录到场，核销记录交接。仍需双方确认完成，可保留未到场说明。</p>
    <el-alert v-if="error" :title="error" type="warning" />
    <template v-if="info">
      <p v-for="r in info.records" :key="r.presenter">
        {{ date(r.consumed) }} ·
        {{
          r.presenter === info.records[0].presenter ? "首次" : "第二次"
        }}交接已核销
      </p>
      <el-button @click="load">更新交接记录</el-button>
      <template v-if="enabled && info.records.length < (info.swap ? 2 : 1)">
        <div v-if="info.buyer || info.swap">
          <p>
            {{
              info.swap
                ? "接收对方物品时出示，交出本人商品时核销"
                : "买家验货后出示给卖家"
            }}
          </p>
          <el-button type="primary" :disabled="busy" @click="send('ISSUE')">{{
            issued ? "刷新并作废旧码" : "出示交接码"
          }}</el-button>
          <div v-if="issued">
            <img :src="qr" alt="当次交接二维码" /><strong>{{
              issued.code
            }}</strong>
            <p>{{ date(issued.expires) }} 前有效，请勿转发。</p>
          </div>
        </div>
        <div v-if="!info.buyer || info.swap">
          <template v-if="!preview"
            ><p>交物后核对接收方的交接码</p>
            <el-input
              v-model="input"
              inputmode="numeric"
              maxlength="6"
              placeholder="六位数字码"
              @input="challenge = undefined" />
            <el-button
              :disabled="busy || !/^[0-9]{6}$/.test(input)"
              @click="send('PREVIEW')"
              >核对交接码</el-button
            >
            <el-button @click="camera ? stop() : start()">{{
              camera ? "关闭相机" : "扫码"
            }}</el-button>
            <label
              >从相册识别<input type="file" accept="image/*" @change="photo"
            /></label>
            <video v-if="camera" ref="video" autoplay muted playsinline
          /></template>
          <template v-else
            ><p>
              本交易尾号 {{ root.slice(-4) }} · 约定第
              {{ preview.version }} 版。请确认已验货交物。
            </p>
            <el-button :disabled="busy" type="primary" @click="send('CONSUME')"
              >确认核销</el-button
            ><el-button @click="reset">取消</el-button></template
          >
        </div>
      </template></template
    >
  </section>
</template>
<style scoped>
.meet {
  padding: 16px;
  overflow-wrap: anywhere;
}
.meet img,
.meet video,
.meet input,
.meet label {
  display: block;
  max-width: 100%;
  margin: 10px 0;
}
.meet strong {
  font-size: 26px;
  letter-spacing: 4px;
}
.meet .el-input {
  max-width: 150px;
  margin: 8px 6px 8px 0;
}
</style>
