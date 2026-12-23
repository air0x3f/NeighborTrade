<script setup lang="ts">
import { ref, watch } from "vue";
import { api } from "../core/api";
import { auth } from "../core/auth";
import { task, kinds, labels, type Row } from "../core/operations";
const { busy, run, error, command, current } = task();
const items = ref<Row[]>([]),
  page = ref(0),
  kind = ref("ALL");
async function load() {
  const data = await api<Row[]>(
    "/api/ops/feed?kind=" + kind.value + "&page=" + page.value,
  );
  if (current()) items.value = data;
}
function change(p: number) {
  page.value = p;
  void run(load);
}
watch(
  () => auth.user?.id,
  () => {
    items.value = [];
    change(0);
  },
  { immediate: true },
);
function act(a: string, x: Row) {
  void run(
    async () => {
      await command({ action: a, id: x.id, version: x.revision, mine: x.mine });
      await load();
    },
    a === "LEAVE" ? "确认取消本次报名？" : undefined,
  );
}
</script>
<template>
  <section
    v-if="items.length || page || kind !== 'ALL' || error"
    class="panel feed"
  >
    <div>
      <strong>社区动态</strong>
      <select
        aria-label="筛选动态"
        v-model="kind"
        :disabled="busy"
        @change="change(0)"
      >
        <option value="ALL">全部动态</option>
        <option v-for="(label, id) in kinds" :key="id" :value="id">
          {{ label }}
        </option>
      </select>
    </div>
    <p role="alert" v-if="error">
      {{ error }} <el-button @click="change(page)">重试</el-button>
    </p>
    <div class="rail">
      <article v-for="x in items" :key="x.id">
        <small
          >{{ kinds[x.kind] }} · {{ x.community || "全站" }}
          {{ x.spot || "" }}</small
        >
        <h3>{{ x.title }}</h3>
        <p>{{ x.body }}</p>
        <small>截至 {{ new Date(x.ends).toLocaleString() }}</small>
        <div v-if="x.productId">
          <RouterLink :to="'/products/' + x.productId">查看推荐商品</RouterLink>
        </div>
        <div v-if="x.kind === 'EVENT'">
          报名 {{ x.joinedCount }} / {{ x.capacity }}
        </div>
        <template v-if="auth.user">
          <el-button
            v-if="x.kind === 'EVENT'"
            :disabled="
              busy ||
              (x.joinedCount >= x.capacity && x.participation !== 'JOINED')
            "
            @click="act(x.participation === 'JOINED' ? 'LEAVE' : 'JOIN', x)"
            >{{
              x.participation === "JOINED" ? labels.LEAVE : "报名"
            }}</el-button
          >
          <el-button
            v-if="x.kind === 'NOTICE'"
            :disabled="busy || x.participation === 'READ'"
            @click="act('READ', x)"
            >{{ x.participation === "READ" ? "已读" : "标为已读" }}</el-button
          > </template
        ><RouterLink v-else-if="x.kind === 'EVENT'" to="/login"
          >登录后报名</RouterLink
        >
      </article>
    </div>
    <el-button v-if="page" :disabled="busy" @click="change(page - 1)"
      >上一页</el-button
    >
    <el-button
      v-if="items.length === 20"
      :disabled="busy"
      @click="change(page + 1)"
      >下一页</el-button
    >
  </section>
</template>
<style scoped>
.feed {
  margin: 16px 0;
  padding: 16px;
}
.feed select {
  padding: 6px;
  border: 1px solid #ccdcd6;
  border-radius: 6px;
}
.rail {
  display: flex;
  gap: 12px;
  overflow: auto;
  padding-top: 12px;
}
.rail article {
  flex: 0 0 min(320px, 97%);
  border: 1px solid #dce7df;
  padding: 14px;
  border-radius: 12px;
  overflow-wrap: anywhere;
}
.rail h3,
.rail p {
  margin: 6px 0;
}
.rail small {
  display: block;
  color: #486957;
  margin-bottom: 8px;
}
.rail p {
  white-space: pre-wrap;
  max-height: 140px;
  overflow: auto;
}
</style>
