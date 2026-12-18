<script setup lang="ts">
import { ref, onMounted } from "vue";
import { ElMessage } from "element-plus";
import { api } from "../core/api";
import { auth } from "../core/auth";
import {
  toggles,
  root,
  intents,
  type Mine,
  type Trade,
  type Profile,
} from "../core/community";
import { lookup } from "../core/identities";
import type { Category, Page } from "../core/models";
import { date, errorText } from "../core/display";
import AvatarUploader from "./AvatarUploader.vue";
const emit = defineEmits<{ saved: [name: string] }>();
const uid = auth.user!.id,
  tab = ref("概览"),
  mine = ref<Mine>(),
  profile = ref<Profile>(),
  recent = ref<Trade[]>([]),
  cats = ref<string[]>([]),
  busy = ref(false),
  error = ref(""),
  foot = ref(false);
const credit = ref<{ badges: string[]; trades: { completed: number } }>();
const navigation = {
  "/my/products": "我的发布",
  "/favorites": "我的收藏",
  "/footprints": "浏览足迹",
  "/social?tab=following": "我的关注",
  "/social?tab=fans": "我的粉丝",
  "/social": "关注动态",
  "/trades": "预约与交易",
  "/exchanges": "我的换物",
  "/trade-coordination": "候补与交接",
  "/reviews": "我的评价",
  "/analytics": "商品分析",
  "/account/access": "账号设置",
};
const privacy = "/api/my/footprints/privacy";
function names(cs: Category[]): string[] {
  return cs.flatMap((c) => [c.name, ...names(c.children || [])]);
}
async function load() {
  busy.value = true;
  error.value = "";
  try {
    const [settings, user, report, history, tree, enabled] = await Promise.all([
      api<Mine>(root),
      api<Profile>("/api/people/" + uid).catch(() => undefined),
      api<NonNullable<typeof credit.value>>(
        "/api/people/" + uid + "/credit",
      ).catch(() => undefined),
      api<Page<Trade>>("/api/my/review-center?size=3"),
      api<Category[]>("/api/categories/tree"),
      api<boolean>(privacy),
    ]);
    mine.value = settings;
    profile.value = user;
    credit.value = report;
    recent.value = history.content;
    cats.value = names(tree);
    foot.value = enabled;
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
async function save() {
  if (!mine.value || busy.value) return;
  if (!mine.value.settings.displayName.trim())
    return ElMessage.warning("请填写昵称");
  busy.value = true;
  try {
    mine.value = await api<Mine>(root, "PUT", mine.value.settings);
    if (auth.user?.id === uid)
      auth.user.displayName = mine.value.settings.displayName;
    emit("saved", mine.value.settings.displayName);
    lookup(uid);
    ElMessage.success("资料与隐私设置已保存");
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
async function record() {
  busy.value = true;
  try {
    await api(privacy, "PUT", { enabled: !foot.value });
    foot.value = !foot.value;
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
onMounted(load);
</script>
<template>
  <section class="panel section-gap nt-stack">
    <div class="nt-line">
      <RouterLink v-if="profile" class="button-link" :to="'/people/' + uid"
        >预览公开主页</RouterLink
      ><small v-if="profile">{{ date(profile.joinedAt) }} 加入</small
      ><el-tag v-for="b in credit?.badges" :key="b">{{ b }}</el-tag>
    </div>
    <el-tabs v-model="tab"
      ><el-tab-pane
        v-for="name in ['概览', '编辑资料', '头像', '隐私设置']"
        :key="name"
        :name="name"
        :label="name"
    /></el-tabs>
    <div v-if="error">
      {{ error }} <el-button @click="load">重试</el-button>
    </div>
    <template v-else-if="mine">
      <template v-if="tab === '概览'">
        <div class="nt-stats">
          <RouterLink
            v-for="it in [
              ['关注', mine.followingCount, '/social?tab=following'],
              ['粉丝', mine.fanCount, '/social?tab=fans'],
              ['收藏', mine.favorites, '/favorites'],
              ['在售', profile?.user.listed, '/my/products'],
              ['成交', credit?.trades.completed, '/trades'],
              ['未读', mine.unread, '/messages'],
            ]"
            :key="String(it[0])"
            :to="String(it[2])"
            ><b>{{ it[1] ?? "—" }}</b
            >{{ it[0] }}</RouterLink
          >
        </div>
        <div class="nt-links">
          <RouterLink
            v-for="(name, path) in navigation"
            :key="path"
            :to="path"
            >{{ name }}</RouterLink
          >
        </div>
        <h3>近期完成</h3>
        <RouterLink
          v-for="item in recent"
          :key="item.reservationId"
          :to="'/trades/' + item.reservationId"
          >{{ item.title }} ·
          {{
            item.sent ? "已评价" : item.canWrite ? "待评价" : "评价已结束"
          }}</RouterLink
        >
        <small v-if="!recent.length">暂无已完成交易</small>
      </template>
      <AvatarUploader v-else-if="tab === '头像'" />
      <el-form v-else label-position="top" @submit.prevent="save">
        <template v-if="tab === '编辑资料'">
          <p>
            昵称始终公开。主页简介与原账户的私人简介分别保存，其他项目的公开范围由隐私设置决定。
          </p>
          <el-form-item label="昵称"
            ><el-input
              v-model="mine.settings.displayName"
              maxlength="100"
              show-word-limit
          /></el-form-item>
          <el-form-item label="主页简介"
            ><el-input
              v-model="mine.settings.bio"
              type="textarea"
              maxlength="300"
              show-word-limit
          /></el-form-item>
          <el-form-item label="个性签名"
            ><el-input v-model="mine.settings.signature" maxlength="80"
          /></el-form-item>
          <div class="nt-grid">
            <el-form-item label="省份（仅自己可见）"
              ><el-input v-model="mine.settings.province" maxlength="32"
            /></el-form-item>
            <el-form-item label="城市"
              ><el-input v-model="mine.settings.city" maxlength="32"
            /></el-form-item>
            <el-form-item label="常用交易区域（仅自己可见）"
              ><el-input v-model="mine.settings.area" maxlength="60"
            /></el-form-item>
            <el-form-item label="上新提醒的交易偏好"
              ><el-select v-model="mine.settings.preference"
                ><el-option
                  v-for="(label, key) in intents"
                  :key="key"
                  :label="label"
                  :value="key" /></el-select
            ></el-form-item>
          </div>
          <el-form-item label="兴趣分类"
            ><el-select
              multiple
              v-model="mine.settings.interests"
              :multiple-limit="10"
              ><el-option v-for="n in cats" :key="n" :value="n" /></el-select
          ></el-form-item>
        </template>
        <template v-else
          ><p>评价默认值仅用于下次填写。公开明细后，访客可从列表得知数量。</p>
          <div class="nt-grid">
            <label class="nt-switch" v-for="(label, key) in toggles" :key="key"
              >{{ label
              }}<el-switch v-model="mine.settings[key]" :aria-label="label"
            /></label>
            <label class="nt-switch"
              >记录浏览足迹（立即生效）<el-switch
                :model-value="foot"
                :disabled="busy"
                @change="record"
            /></label></div
        ></template>
        <el-button type="primary" native-type="submit" :loading="busy"
          >保存资料与隐私设置</el-button
        ></el-form
      > </template
    ><el-skeleton v-else animated :rows="4" />
  </section>
</template>
