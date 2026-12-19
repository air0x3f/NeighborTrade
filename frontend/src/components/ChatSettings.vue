<script setup lang="ts">
import { ref, onMounted, watch } from "vue";
import { api } from "../core/api";
import { base, myPrefs, type Pref, chatError } from "../core/chat";
import { ElMessage } from "element-plus";
import PersonLink from "./PersonLink.vue";
const p = ref<Pref>(),
  blocks = ref<{ peerId: string; since: string }[]>([]),
  busy = ref(false),
  error = ref(""),
  dirty = ref(false);
const opts = {
  images: "接收陌生人图片",
  alerts: "新私聊站内提醒",
  preview: "在列表显示消息摘要",
  sound: "提醒声音",
  receipts: "向对方显示已读进度",
};
async function load() {
  try {
    const [settings, list] = await Promise.all([
      api<Pref>(base + "/settings"),
      api<typeof blocks.value>(base + "/blocks"),
    ]);
    p.value = settings;
    blocks.value = list;
    dirty.value = false;
    error.value = "";
  } catch (e) {
    error.value = chatError(e);
  }
}
watch(myPrefs, (v) => {
  if (v && !dirty.value) void load();
});
onMounted(load);
async function save() {
  if (!p.value || busy.value) return;
  busy.value = true;
  try {
    await api(base + "/settings", "PUT", p.value);
    await load();
    myPrefs.value = p.value;
    ElMessage.success("私聊设置已保存");
  } catch (e) {
    error.value = chatError(e);
  } finally {
    busy.value = false;
  }
}
async function remove(peer: string) {
  try {
    await api(base + "/blocks/" + peer + "?on=false", "PUT");
    blocks.value = blocks.value.filter((b) => b.peerId !== peer);
  } catch (e) {
    error.value = chatError(e);
  }
}
function move(i: number) {
  const l = p.value?.phrases;
  if (l && i) {
    l.splice(i - 1, 0, ...l.splice(i, 1));
    dirty.value = true;
  }
}
</script>
<template>
  <section
    class="panel im-settings"
    @input="dirty = true"
    @change="dirty = true"
  >
    <h2>私聊与隐私</h2>
    <el-alert v-if="error" :title="error" type="error" /><el-button
      v-if="error"
      @click="load"
      >重新读取</el-button
    >
    <template v-if="p"
      ><label
        >谁可以给我发消息
        <el-select v-model="p.audience" @change="dirty = true"
          ><el-option
            v-for="(v, k) in {
              ALL: '所有符合条件的用户',
              FOLLOWING: '我关注的人',
              MUTUAL: '互相关注的人',
              TRADE: '有已接受交易的用户',
            }"
            :key="k"
            :label="v"
            :value="k" /></el-select
      ></label>
      <div class="im-switches">
        <label v-for="(v, k) in opts" :key="k"
          >{{ v }}<el-switch v-model="p[k]" @change="dirty = true"
        /></label>
      </div>
      <p class="muted">
        关闭回执仍会记录自己的已读位置。允许发图的对象包括你关注、已有交易或你主动发过消息的用户。免打扰会话保留未读数。
      </p>
      <h3>常用语 · {{ p.phrases.length }} / 20</h3>
      <div v-for="(_, i) in p.phrases" :key="i" class="im-line">
        <el-input
          v-model="p.phrases[i]"
          maxlength="150"
          placeholder="输入常用语"
        /><el-button :disabled="!i" @click="move(i)">上移</el-button
        ><el-button
          @click="
            p.phrases.splice(i, 1);
            dirty = true;
          "
          >删除</el-button
        >
      </div>
      <div class="im-line">
        <el-button
          :disabled="p.phrases.length >= 20"
          @click="
            p.phrases.push('');
            dirty = true;
          "
          >新增常用语</el-button
        ><el-button
          type="primary"
          :disabled="p.phrases.some((x) => !x.trim())"
          :loading="busy"
          @click="save"
          >保存私聊设置</el-button
        >
      </div>
      <h3>黑名单</h3>
      <p v-if="!blocks.length" class="muted">暂无拉黑的用户</p>
      <div v-for="b in blocks" :key="b.peerId" class="im-line">
        <PersonLink :id="b.peerId" /><small>{{ b.since.slice(0, 10) }}</small
        ><el-button @click="remove(b.peerId)">解除拉黑</el-button>
      </div></template
    >
  </section>
</template>
