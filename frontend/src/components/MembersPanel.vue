<script setup lang="ts">
import ContactLink from "../components/ContactLink.vue";

import { ref, onMounted, onBeforeUnmount } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { auth } from "../core/auth";
import { api, query } from "../core/api";
import { root, type Member } from "../core/community";
import { updateIdentity, pending, people, changed } from "../core/identities";
import { date, errorText } from "../core/display";
import type { Page } from "../core/models";
import PersonLink from "./PersonLink.vue";
import FollowButton from "./FollowButton.vue";
const props = defineProps<{ owner: string; fans: boolean }>(),
  manage = !props.fans && props.owner === auth.user?.id;
const q = ref(""),
  oldest = ref(false),
  mutual = ref(false),
  selected = ref<string[]>([]),
  page = ref(1),
  data = ref<Page<Member>>(),
  error = ref(""),
  busy = ref(false);
let seq = 0;
async function load(reset = false) {
  const key = ++seq;
  error.value = "";
  busy.value = true;
  selected.value = [];
  if (reset) page.value = 1;
  try {
    const res = await api<Page<Member>>(
      "/api/people/" +
        props.owner +
        "/members" +
        query({
          fans: props.fans,
          q: q.value,
          oldest: oldest.value,
          mutual: mutual.value,
          page: page.value - 1,
        }),
    );
    if (key !== seq) return;
    res.content.forEach((r) => updateIdentity(r.user));
    data.value = res;
    if (!res.content.length && page.value > 1) await load(true);
  } catch (e) {
    if (key === seq) error.value = errorText(e);
  } finally {
    if (key === seq) busy.value = false;
  }
}
const refresh = () => load();
onMounted(() => {
  refresh();
  window.addEventListener("nt-community", refresh);
});
onBeforeUnmount(() => {
  seq++;
  window.removeEventListener("nt-community", refresh);
});
async function alerts(id: string) {
  const r = people[id]?.relation;
  if (!r || pending.has(id)) return;
  pending.add(id);
  try {
    r.alerts = await api(
      root + "/following/" + id + "/alerts?enabled=" + !r.alerts,
      "PUT",
    );
    ElMessage.success("已更新上新提醒");
  } catch (e) {
    ElMessage.error(errorText(e));
  } finally {
    pending.delete(id);
  }
}
async function remove() {
  const ids = [...selected.value];
  if (
    !ids.length ||
    !(await ElMessageBox.confirm(
      "同时关闭所选卖家的上新提醒，保留已收藏商品。",
      "取消关注 " + ids.length + " 人",
    ).catch(() => false))
  )
    return;
  busy.value = true;
  try {
    await api(root + "/unfollow", "POST", ids);
    ids.forEach((id) => delete people[id]);
    changed();
  } catch (e) {
    ElMessage.error(errorText(e));
    busy.value = false;
  }
}
</script>
<template>
  <div class="nt-stack">
    <form class="nt-line" @submit.prevent="load(true)">
      <el-input
        style="max-width: 230px"
        v-model="q"
        placeholder="按昵称搜索"
        clearable
        maxlength="100"
      />
      <el-checkbox v-model="oldest">最早关注优先</el-checkbox
      ><el-checkbox v-model="mutual">只看互关</el-checkbox>
      <el-button native-type="submit" :loading="busy">查询</el-button
      ><el-button
        v-if="manage"
        :disabled="!selected.length || busy"
        @click="remove"
        >批量取消关注</el-button
      >
    </form>
    <div v-if="error">
      {{ error }} <el-button @click="refresh">重试</el-button>
    </div>
    <el-skeleton v-else-if="busy" animated />
    <template v-else-if="data"
      ><el-empty v-if="!data.content.length" description="暂无符合条件的用户" />
      <div
        v-for="{ user, followedAt } in data.content"
        :key="user.userId"
        class="nt-line nt-member"
      >
        <el-checkbox
          v-if="manage"
          :model-value="selected.includes(user.userId)"
          @change="
            (v: unknown) =>
              (selected = v
                ? [...selected, user.userId]
                : selected.filter((k) => k !== user.userId))
          "
          :aria-label="'选择' + user.displayName"
        />
        <div class="nt-grow">
          <ContactLink :peer="user.userId" block label="私聊" /><PersonLink
            :id="user.userId"
            :fallback="user.displayName"
          />
          <el-tag v-for="b in user.badges" :key="b">{{ b }}</el-tag>
          <p v-if="user.signature">{{ user.signature }}</p>
          <small
            ><template v-if="followedAt"
              >{{ date(followedAt) }} 关注 · </template
            >{{ user.listed }} 件在售
            <span v-if="user.latest">
              · 最近发布 {{ date(user.latest) }}</span
            ></small
          >
        </div>
        <div class="nt-line">
          <label v-if="manage && people[user.userId]"
            >上新提醒
            <el-switch
              :model-value="people[user.userId].relation.alerts"
              :disabled="pending.has(user.userId)"
              @change="alerts(user.userId)"
              aria-label="上新提醒"
          /></label>
          <FollowButton :id="user.userId" />
        </div>
      </div>
      <el-pagination
        v-if="data.totalPages > 1"
        layout="prev,pager,next"
        :pager-count="5"
        :total="data.totalElements"
        :page-size="12"
        v-model:current-page="page"
        @current-change="load()"
    /></template>
  </div>
</template>
