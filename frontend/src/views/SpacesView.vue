<script setup lang="ts">
import { computed, ref, watch, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, getSessionVersion } from "../core/api";
import { auth, hasRole } from "../core/auth";
import { errorText } from "../core/display";
import { mapAdapter, type Point } from "../core/local";
import { ElMessage, ElMessageBox } from "element-plus";
const map = mapAdapter(import.meta.env.VITE_MAP_PROVIDER);
const route = useRoute(),
  router = useRouter();
const admin = computed(() => hasRole("ADMIN")),
  user = computed(() => hasRole("USER"));
const spaces = ref<any[]>([]),
  spots = ref<any[]>([]),
  queue = ref<any[]>([]),
  products = ref<any[]>([]),
  categories = ref<any[]>([]);
const busy = ref(false),
  error = ref(""),
  message = ref("未定位，可手动选择社区中心。"),
  center = ref<Point>(),
  chosen = ref<any>(),
  editing = ref<any>(),
  point = ref<any>();
const types: Record<string, string> = {
  SCHOOL: "学校",
  CAMPUS: "校区",
  ESTATE: "小区",
};
const states: Record<string, string> = {
  PENDING: "待审核",
  JOINED: "已加入",
  REJECTED: "已拒绝",
  LEFT: "已退出",
  NONE: "未核验",
  APPROVED: "核验通过",
};
const tab = ref(String(route.query.tab || "near")),
  q = ref(""),
  kind = ref(""),
  page = ref(Number(route.query.page || 0)),
  space = ref(String(route.query.space || "")),
  radius = ref(Number(route.query.radius || 5)),
  zone = ref(String(route.query.zone || "")),
  category = ref(String(route.query.category || "")),
  prefer = ref(route.query.prefer === "1");
const shown = computed(() =>
  spaces.value.filter(
    (s) =>
      (!kind.value || kind.value === s.kind) &&
      (s.name + s.area).includes(q.value.trim()),
  ),
);
const preferred = computed(() =>
  spaces.value.find((s) => s.preferred && s.active),
);
const groups = computed(() => {
  const map = new Map<string, any[]>();
  if (center.value)
    for (const p of products.value.slice(0, 20)) {
      if (p.lat == null) continue;
      const key = p.lat + "," + p.lng;
      if (!map.has(key)) map.set(key, []);
      map.get(key)!.push(p);
    }
  return [...map.values()];
});
let seq = 0;
async function all(path: string) {
  const out: any[] = [];
  for (let i = 0; ; i++) {
    const batch = await api<any[]>(path + "?page=" + i);
    out.push(...batch.slice(0, 20));
    if (batch.length <= 20) return out;
  }
}
async function load() {
  const v = getSessionVersion();
  const [s, b, r] = await Promise.all([
    all("/api/spaces"),
    all("/api/spaces/spots"),
    admin.value ? all("/api/spaces/requests") : Promise.resolve([]),
  ]);
  if (v !== getSessionVersion()) return;
  spaces.value = s;
  spots.value = b;
  queue.value = r;
  if (!center.value) {
    const origin = s.find(
      (x) => String(x.id) === route.query.origin && x.active,
    );
    if (origin) manual(origin);
  }
}
const origin = ref("");
function manual(s: any) {
  origin.value = s?.id || "";
  center.value = s ? { lat: Number(s.lat), lng: Number(s.lng) } : undefined;
  message.value = s ? "参考点为" + s.name + "公开中心。" : "已清除定位。";
}
function locate() {
  manual(null);
  const deny = () => (message.value = "未获得位置，请选择社区或区域。");
  if (!window.isSecureContext || !navigator.geolocation) return deny();
  message.value = "正在请求一次定位。";
  navigator.geolocation.getCurrentPosition(
    (p) => {
      center.value = {
        lat: +p.coords.latitude.toFixed(3),
        lng: +p.coords.longitude.toFixed(3),
      };
      message.value =
        "浏览器单次定位，按约百米网格计算。设备精度约 " +
        Math.round(p.coords.accuracy) +
        " 米。";
      void search();
    },
    deny,
    { timeout: 8000, maximumAge: 0 },
  );
}
async function search(index = 0) {
  const id = ++seq,
    session = getSessionVersion();
  busy.value = true;
  error.value = "";
  page.value = index;
  chosen.value = null;
  products.value = [];
  try {
    const query = {
      tab: tab.value,
      page: index,
      space: space.value,
      zone: zone.value,
      radius: radius.value,
      category: category.value,
      origin: origin.value,
      prefer: prefer.value ? "1" : "0",
    };
    await router.replace({ path: "/spaces", query });
    const params = new URLSearchParams({
      radius: String(radius.value),
      page: String(index),
      space: space.value || "0",
      category: category.value || "0",
      gift: String(zone.value === "gift"),
      graduation: String(zone.value === "grad"),
      unknown: String(zone.value === "unknown"),
      preferred: prefer.value ? preferred.value?.id || "0" : "0",
    });
    if (center.value && zone.value !== "unknown") {
      params.set("lat", String(center.value.lat));
      params.set("lng", String(center.value.lng));
    }
    const result = await api<any[]>("/api/spaces/nearby?" + params);
    if (id === seq && session === getSessionVersion()) products.value = result;
  } catch (e) {
    error.value = errorText(e);
  } finally {
    if (id === seq) busy.value = false;
  }
}
async function write(path: string, data: any) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    await api("/api/spaces" + path, "POST", data);
    editing.value = point.value = null;
    await load();
    await search(page.value);
    ElMessage.success("操作已保存");
  } catch (e) {
    error.value = errorText(e);
    ElMessage.error(error.value);
  } finally {
    busy.value = false;
  }
}
async function act(s: any, action: string) {
  let evidence;
  try {
    if (action === "PROVE")
      evidence = (
        await ElMessageBox.prompt(
          "仅填写虚构核验编号，4 至 32 位字母、数字或下划线。审核后清除，不要提供证件号码。",
          "自愿社区身份核验",
        )
      ).value;
    if (["EXIT", "REVOKE", "DENY", "DECLINE"].includes(action))
      await ElMessageBox.confirm("确认执行此操作？");
  } catch {
    return;
  }
  await write("/" + (s.spaceId || s.id) + "/membership", {
    action,
    evidence,
    target: s.userId,
    revision: s.userId ? s.revision : s.memberRevision || 0,
  });
}
function flatten(a: any[]): any[] {
  return a.flatMap((x) => [x, ...flatten(x.children || [])]);
}
async function initialize() {
  try {
    await load();
    categories.value = flatten(await api<any[]>("/api/categories/tree"));
    await search(page.value);
  } catch (e) {
    error.value = errorText(e);
  }
}
onMounted(initialize);
watch(
  () => auth.user?.id,
  () => {
    seq++;
    spaces.value = [];
    queue.value = [];
    products.value = [];
    chosen.value = point.value = editing.value = null;
    manual(null);
    void initialize();
  },
);
function select(p: any) {
  chosen.value = p;
  document
    .getElementById("local-" + p.id)
    ?.scrollIntoView({ block: "nearest" });
}
function choose(s: any) {
  manual(s);
  space.value = s.id;
  tab.value = "near";
  void search();
}
</script>
<template>
  <main class="spaces">
    <h1>社区与附近</h1>
    <el-radio-group v-model="tab" @change="search()"
      ><el-radio-button value="near">附近闲置</el-radio-button
      ><el-radio-button value="mine">我的社区</el-radio-button
      ><el-radio-button v-if="admin" value="manage"
        >社区管理</el-radio-button
      ></el-radio-group
    >
    <el-alert v-if="error" type="warning" :title="error" /><el-button
      v-if="error"
      @click="initialize"
      >重新加载</el-button
    >
    <template v-if="tab === 'near'">
      <div class="controls">
        <el-select
          v-model="space"
          clearable
          filterable
          placeholder="按社区筛选"
          @change="search()"
          ><el-option
            v-for="s in spaces.filter((x) => x.active)"
            :key="s.id"
            :value="s.id"
            :label="types[s.kind] + ' · ' + s.name"
        /></el-select>
        <el-select
          v-model="category"
          clearable
          placeholder="全部分类"
          @change="search()"
          ><el-option
            v-for="c in categories"
            :key="c.id"
            :value="c.id"
            :label="c.name"
        /></el-select>
        <el-select placeholder="社区闲置" v-model="zone" @change="search()"
          ><el-option label="社区闲置" value="" /><el-option
            label="免费赠送"
            value="gift" /><el-option label="毕业季" value="grad" /><el-option
            label="位置未知"
            value="unknown"
        /></el-select>
        <el-checkbox v-if="preferred" v-model="prefer" @change="search()"
          >常用社区优先</el-checkbox
        >
      </div>
      <template v-if="zone !== 'unknown'">
        <div class="controls">
          <el-button @click="locate">获取一次位置</el-button>
          <el-select
            v-model="origin"
            filterable
            clearable
            placeholder="手选区域或社区中心"
            @change="
              manual(spaces.find((s) => s.id === origin));
              search();
            "
            ><el-option
              v-for="s in spaces.filter((x) => x.active)"
              :key="s.id"
              :label="s.area + ' · ' + s.name"
              :value="s.id"
          /></el-select>
          <el-radio-group v-model="radius" @change="search()"
            ><el-radio-button v-for="k in [1, 3, 5, 10]" :key="k" :value="k"
              >{{ k }} km</el-radio-button
            ></el-radio-group
          >
        </div>
        <p>
          {{ message }} {{ map.label }} · WGS84
          公共中心，地表直线估算，非路线距离。点位仅汇总本页。
        </p>
        <div class="map" v-if="center">
          <span>北 ↑</span><i>中心</i>
          <button
            v-for="g in groups"
            :key="g[0].id"
            :class="{ focus: g.includes(chosen) }"
            :style="{
              left: map.project(center, g[0], radius).left + '%',
              top: map.project(center, g[0], radius).top + '%',
            }"
            :title="g[0].name"
            @click="select(g[(g.indexOf(chosen) + 1) % g.length])"
          >
            {{ g.length }}
          </button>
        </div>
        <el-button v-if="center" @click="search()">重新搜索此范围</el-button>
        <el-button
          v-if="chosen?.spaceId"
          @click="
            manual(spaces.find((x) => x.id === chosen.spaceId));
            search();
          "
          >以所选社区为中心</el-button
        >
      </template>
      <div class="grid" v-loading="busy">
        <article
          v-for="p in products.slice(0, 20)"
          :id="'local-' + p.id"
          :key="p.id"
          :class="{ selected: p === chosen }"
        >
          <button @click="select(p)">
            {{ p.name || "位置未知" }}
            {{
              p.meters == null
                ? ""
                : " · 约 " + (p.meters / 1000).toFixed(1) + " 公里"
            }}
          </button>
          <RouterLink :to="'/products/' + p.id">{{
            p.title
          }}</RouterLink><strong>¥ {{ p.price }}</strong>
        </article>
      </div>
      <p v-if="!products.length && !busy">
        当前范围暂无闲置。<RouterLink
          :to="{ path: '/publish', query: { space } }"
          >发布闲置</RouterLink
        >
      </p>
      <el-button :disabled="!page || busy" @click="search(page - 1)"
        >上一页</el-button
      >
      第 {{ page + 1 }} 页
      <el-button
        :disabled="products.length <= 20 || busy"
        @click="search(page + 1)"
        >下一页</el-button
      >
    </template>
    <template v-else>
      <div v-if="admin && tab === 'manage'">
        <h2>加入与核验申请</h2>
        <p v-if="!queue.length">没有待审申请。</p>
        <article v-for="r in queue" :key="r.spaceId + r.userId">
          {{ r.name }} · 用户尾号 {{ String(r.userId).slice(-4) }} ·
          {{ r.evidence ? "核验编号 " + r.evidence : "申请加入" }}
          <el-button @click="act(r, r.evidence ? 'VERIFY' : 'ALLOW')"
            >通过</el-button
          ><el-button @click="act(r, r.evidence ? 'DECLINE' : 'DENY')"
            >拒绝</el-button
          >
        </article>
        <el-button
          @click="
            editing = {
              name: '',
              area: '',
              description: '',
              kind: 'CAMPUS',
              lat: 0,
              lng: 0,
              active: true,
            }
          "
          >新建社区</el-button
        >
      </div>
      <div class="controls">
        <el-input v-model="q" placeholder="搜索名称或地区" /><el-select
          v-model="kind"
          clearable
          placeholder="学校、校区或小区"
          ><el-option
            v-for="(label, k) in types"
            :value="k"
            :label="label"
            :key="k"
        /></el-select>
      </div>
      <p>加入仅表示社区成员资格，不代表实名、学籍或产权认证。</p>
      <p v-if="!shown.length">暂无匹配社区。</p>
      <article v-for="s in shown" :key="s.id">
        <h3>
          {{ s.name }} · {{ types[s.kind] }} {{ s.active ? "" : "（停用）" }}
        </h3>
        <p>{{ s.area }} · {{ s.description }}</p>
        <el-button v-if="s.active" @click="choose(s)">浏览社区</el-button>
        <template v-if="user && tab === 'mine'"
          >{{ states[s.state] || "未加入" }}
          <el-button v-if="s.state === 'PENDING'" @click="act(s, 'WITHDRAW')"
            >撤回申请</el-button
          >
          <template v-else-if="s.state === 'JOINED'">
            {{ states[s.verification]
            }}<el-button
              v-if="s.active && !s.preferred"
              @click="act(s, 'PREFER')"
              >设为常用</el-button
            ><b v-if="s.preferred">常用</b>
            <el-button
              v-if="s.active && ['NONE', 'REJECTED'].includes(s.verification)"
              @click="act(s, 'PROVE')"
              >申请核验</el-button
            >
            <el-button
              v-if="['APPROVED', 'PENDING'].includes(s.verification)"
              @click="act(s, 'REVOKE')"
              >撤销核验</el-button
            >
            <el-button @click="act(s, 'EXIT')">退出社区</el-button></template
          >
          <el-button v-else-if="s.active" @click="act(s, 'APPLY')"
            >申请加入</el-button
          ></template
        >
        <template v-if="admin && tab === 'manage'"
          ><el-button @click="editing = { ...s }">编辑社区</el-button>
          <el-button
            @click="
              point = {
                spaceId: s.id,
                name: '',
                location: '',
                opens: '08:00',
                closes: '20:00',
                accessibility: '',
                active: true,
              }
            "
            >新增交接点</el-button
          ></template
        >
        <p v-for="b in spots.filter((b) => b.spaceId === s.id)" :key="b.id">
          {{ b.name }} · {{ b.location }} · {{ b.opens }}–{{
            b.closes
          }}
          北京时间 {{ b.accessibility }}
          {{
            !b.active
              ? "停用"
              : b.closedUntil
                ? "临时关闭至 " + b.closedUntil
                : ""
          }}
          <el-button v-if="admin && tab === 'manage'" @click="point = { ...b }"
            >编辑交接点</el-button
          >
        </p>
      </article></template
    >
    <el-dialog
      v-if="editing"
      :model-value="!!editing"
      title="社区资料"
      width="min(460px,94vw)"
      @close="editing = null"
    >
      <el-form label-position="top"
        ><el-form-item label="名称"
          ><el-input v-model="editing.name"
        /></el-form-item>
        <el-form-item label="类型"
          ><el-select v-model="editing.kind"
            ><el-option
              v-for="(label, k) in types"
              :key="k"
              :label="label"
              :value="k" /></el-select
        ></el-form-item>
        <el-form-item label="地区"
          ><el-input v-model="editing.area" /></el-form-item
        ><el-form-item label="介绍"
          ><el-input v-model="editing.description"
        /></el-form-item>
        公共中心 WGS84 纬度、经度
        <el-input-number
          v-model="editing.lat"
          :precision="6"
          :min="-90"
          :max="90"
        /><el-input-number
          v-model="editing.lng"
          :precision="6"
          :min="-180"
          :max="180"
        />
        <el-switch v-model="editing.active" active-text="启用" /><el-button
          :loading="busy"
          @click="write('', editing)"
          >保存社区</el-button
        ></el-form
      ></el-dialog
    >
    <el-dialog
      v-if="point"
      :model-value="!!point"
      title="公共点资料"
      width="min(460px,94vw)"
      @close="point = null"
    >
      <el-form label-position="top"
        ><el-form-item label="名称"
          ><el-input v-model="point.name" /></el-form-item
        ><el-form-item label="公开位置"
          ><el-input v-model="point.location"
        /></el-form-item>
        <el-form-item label="北京时间"
          ><input type="time" v-model="point.opens" /> 至
          <input type="time" v-model="point.closes"
        /></el-form-item>
        <el-form-item label="无障碍说明"
          ><el-input v-model="point.accessibility" /></el-form-item
        ><el-date-picker
          type="datetime"
          v-model="point.closedUntil"
          placeholder="临时关闭至"
        />
        <el-switch v-model="point.active" active-text="启用" /><el-button
          :loading="busy"
          @click="write('/spots', point)"
          >保存交接点</el-button
        ></el-form
      ></el-dialog
    >
  </main>
</template>
<style scoped>
.spaces {
  max-width: 100%;
  overflow-wrap: anywhere;
}
.controls,
.grid {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin: 16px 0;
}
.controls > * {
  max-width: 205px;
}
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(215px, 100%), 1fr));
}
article {
  background: var(--el-bg-color);
  border: 1px solid #cddfd7;
  border-radius: 16px;
  padding: 16px;
  margin: 10px 0;
  line-height: 2;
}
article a {
  display: block;
  font-size: 18px;
  font-weight: 600;
}
article button:not(.el-button) {
  cursor: pointer;
  background: none;
  border: 0;
  color: #306659;
  padding: 0;
}
.selected {
  border-color: #117768;
  background: #f1faf7;
}
.map {
  width: min(100%, 360px);
  aspect-ratio: 1;
  position: relative;
  border-radius: 50%;
  border: 1px solid #9bccc4;
  background: repeating-radial-gradient(
    circle,
    #eff9f6,
    #eff9f6 17%,
    #cde8df 17.5%,
    #eff9f6 18%
  );
  margin: 18px auto;
}
.map i,
.map button {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
}
.map button {
  cursor: pointer;
  color: white;
  background: #166653;
  border-radius: 50%;
  border: 0;
  width: 32px;
  height: 32px;
}
.map button.focus {
  background: #984300;
}
.spaces :deep(.el-radio-group) {
  max-width: 100%;
  flex-wrap: wrap;
}
</style>
