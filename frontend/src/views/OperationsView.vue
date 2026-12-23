<script setup lang="ts">
import { ref, reactive, computed, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessageBox, ElMessage } from "element-plus";
import { hasRole } from "../core/auth";
import { api, query } from "../core/api";
import {
  task,
  windowDays,
  labels,
  kinds,
  download,
  type Row,
} from "../core/operations";
const route = useRoute(),
  router = useRouter(),
  admin = hasRole("ADMIN"),
  staff = hasRole("OPERATOR", "ADMIN"),
  audit = hasRole("ADMIN", "AUDITOR");
const personal = route.path === "/my/reports";
const tabs = personal
  ? ["我的举报"]
  : [
      ...(staff ? ["数据概览", "内容运营", "运行健康"] : []),
      ...(audit ? ["审核待办"] : []),
      ...(admin ? ["分类维护", "违规举报"] : []),
    ];
const tab = ref(
  tabs.includes(String(route.query.tab)) ? String(route.query.tab) : tabs[0]!,
);
const { run, command, current, busy, error } = task();
const board = ref<Row>(),
  health = ref<Row>(),
  queue = ref<Row>(),
  list = ref<Row[]>([]),
  page = ref(0);
const today = windowDays(1).end;
const filter = reactive({
  start: String(route.query.start || windowDays(7).start),
  end: String(route.query.end || today),
  category: String(route.query.category || ""),
  space: String(route.query.space || ""),
  intent: String(route.query.intent || "ALL"),
});
const args = () => ({
  ...filter,
  category: filter.category || null,
  space: filter.space || null,
});
const choices = ref<Row[]>([]),
  spaces = ref<Row[]>([]),
  spots = ref<Row[]>([]);
const catalog = ref<Row>(),
  cat = ref<Row>({
    id: "",
    name: "",
    parentId: "",
    active: true,
    sortOrder: 0,
  });
const now = () => new Date(Date.now() + 28800000).toISOString().slice(0, 16);
const content = reactive<Row>({
  kind: "NOTICE",
  title: "",
  body: "",
  audience: "ALL",
  spaceId: "",
  spotId: "",
  productId: "",
  capacity: 20,
  weight: 0,
  start: now(),
  end: new Date(Date.now() + 7 * 86400000 + 28800000)
    .toISOString()
    .slice(0, 16),
});
const chosen = ref<string[]>([]),
  feedback = ref<string[]>([]),
  table = ref(false);
const metrics: Record<string, string> = {
  completed: "完成交易 · 根",
  amount: "完成出售额 · 元",
  reservations: "新增预约 · 根",
  activeBuyers: "预约买家 · 人",
  registrations: "注册 · 人",
  published: "最近上架 · 件",
  accepted: "接受预约 · 根",
  cancelled: "取消预约 · 根",
  items: "流转 · 件",
  views: "有效浏览 · 次",
  favorites: "新增收藏 · 次",
  inquiryBase: "议价咨询 · 单",
  demandBase: "发布需求 · 条",
  swaps: "完成换物 · 根",
  verified: "核销预约 · 笔",
  reports: "举报 · 起",
  minutes: "结案均时 · 分钟",
  completionRate: "七日完成率",
  inquiryRate: "七日议价转化",
  retentionRate: "七日复约率",
  demandRate: "七日需求转化",
};
const snapshots: Record<string, string> = {
  listed: "可预约商品",
  pendingProducts: "商品待审",
  openReports: "未结举报",
  dead: "死亡任务",
  overdue: "到期积压",
};
const links: Record<string, string[]> = {
  products: ["商品审核", "/audit"],
  avatars: ["头像审核", "/moderation"],
  spaces: ["社区认证", "/spaces"],
  demands: ["需求审核", "/demands"],
  chat: ["聊天举报", "/chat-reports"],
  reports: ["违规举报", "/operations?tab=违规举报"],
};
const roleNames: Record<string, string> = {
  ALL: "所有访客",
  USER: "普通用户",
  AUDITOR: "审核员",
  ADMIN: "管理员",
  OPERATOR: "运营人员",
};
const statusNames: Record<string, string> = {
  PENDING: "等待",
  RUNNING: "处理中",
  SUCCEEDED: "成功",
  DEAD: "终止",
  FAILED: "失败",
  CANCELLED: "取消",
  SENT: "已发送",
};
const flatten = (items: Row[]): Row[] =>
  items.flatMap((x) => [x, ...flatten(x.children || [])]);
const formQuery = () => ({ tab: tab.value, ...filter });
function remember() {
  if (!personal) void router.replace({ query: formQuery() });
}
async function load() {
  let data: any;
  const key = tab.value;
  const path: Record<string, string> = {
    数据概览: "board" + query(args()),
    内容运营: "contents?page=" + page.value,
    分类维护: "categories?id=" + (cat.value.id || 0),
    审核待办: "queue",
    运行健康: "health",
    违规举报: "reports?desk=true&page=" + page.value,
    我的举报: "reports?page=" + page.value,
  };
  data = await api("/api/ops/" + path[key]);
  if (!current() || key !== tab.value) return;
  if (key === "数据概览") {
    board.value = data;
    applied.value = JSON.stringify(args());
  } else if (key === "审核待办") queue.value = data;
  else if (key === "运行健康") health.value = data;
  else if (key === "分类维护") catalog.value = data;
  else list.value = data;
}
async function options() {
  if (!staff) return;
  choices.value = flatten(await api<Row[]>("/api/categories/tree"));
  async function all(path: string) {
    const out: Row[] = [];
    for (let i = 0; ; i++) {
      const batch = await api<Row[]>(path + "?page=" + i);
      out.push(...batch.slice(0, 20));
      if (batch.length <= 20 || !current()) return out;
    }
  }
  spaces.value = await all("/api/spaces");
  spots.value = await all("/api/spaces/spots");
}
function switchTab(t: string, p = 0) {
  if (busy.value) return;
  tab.value = t;
  page.value = p;
  chosen.value = [];
  feedback.value = [];
  list.value = [];
  remember();
  void run(async () => {
    await load();
    if (t === "内容运营" || t === "数据概览") await options();
  });
}
onMounted(() =>
  run(async () => {
    await load();
    await options();
  }),
);
const applied = ref(JSON.stringify(args()));
const stale = computed(() => applied.value !== JSON.stringify(args()));
function refresh(days?: number) {
  if (busy.value) return;
  if (days) Object.assign(filter, windowDays(days));
  remember();
  void run(async () => {
    await load();
    applied.value = JSON.stringify(args());
  });
}
const peak = computed(() =>
  Math.max(
    1,
    ...(board.value?.current.days || []).map((x: Row) => Number(x.completed)),
  ),
);
function save() {
  void run(async () => {
    const event = content.kind === "EVENT";
    await command({
      ...content,
      action: "SAVE",
      start: new Date(content.start + ":00+08:00").toISOString(),
      end: new Date(content.end + ":00+08:00").toISOString(),
      spotId: event ? content.spotId : "",
      productId: content.kind === "FEATURE" ? content.productId : "",
      capacity: event ? content.capacity : 0,
    });
    content.body = "";
    content.title = "";
    page.value = 0;
    await load();
    ElMessage.success("已保存为草稿");
  }, "按预览保存草稿？发布后才会展示。");
}
function batch(rows: Row[], action: string) {
  void run(
    async () => {
      feedback.value = [];
      for (const x of rows) {
        if (!current()) return;
        try {
          await command({ id: x.id, action, version: x.revision });
          feedback.value.push(x.title + " · 成功");
        } catch (e) {
          feedback.value.push(x.title + " · " + (e as Error).message);
        }
      }
      chosen.value = [];
      await load();
    },
    labels[action] +
      "以下 " +
      rows.length +
      " 条：" +
      rows.map((x) => x.title + "（" + roleNames[x.audience] + "）").join("、"),
  );
}
const selected = computed(() =>
  list.value.filter((x) => chosen.value.includes(x.id)),
);
function choose(x?: Row) {
  cat.value = x
    ? { ...x, active: !!x.active }
    : { id: "", parentId: "", name: "", active: true, sortOrder: 0 };
  catalog.value = undefined;
  void run(load);
}
function changeCategory() {
  const c = catalog.value!;
  void run(
    async () => {
      await command({ ...cat.value, action: "CATEGORY", version: c.revision });
      cat.value = {
        id: "",
        name: "",
        parentId: "",
        active: true,
        sortOrder: 0,
      };
      await load();
      await options();
      ElMessage.success("分类已更新");
    },
    "确认变更「" +
      cat.value.name +
      "」？关联商品 " +
      c.products +
      " 件、需求 " +
      c.demands +
      " 条、子类 " +
      c.children +
      " 个。",
  );
}
function decide(x: Row, action: string) {
  void run(
    async () => {
      const body: Row = { id: x.id, version: x.revision, action };
      if (action !== "CLAIM") {
        const { value } = await ElMessageBox.prompt(
          action === "TRANSFER"
            ? "接收管理员编号"
            : "请填写理由，不要填写私人资料",
          action === "APPEAL" ? "申请复核" : labels[action],
          {
            inputType: action === "TRANSFER" ? "text" : "textarea",
            inputValidator: (s) =>
              (!!s?.trim() && s.length <= 500) || "请填写 1 至 500 字",
          },
        );
        body[action === "TRANSFER" ? "to" : "reason"] = value.trim();
      }
      if (!current()) return;
      await command(body);
      await load();
      ElMessage.success("已记录处理结果");
    },
    action === "CLAIM" ? "确认领取此项举报？" : undefined,
  );
}
</script>
<template>
  <div class="ops">
    <header>
      <div>
        <small>邻里易物 / {{ personal ? "服务记录" : "平台管理" }}</small>
        <h1>{{ personal ? "我的举报" : "运营工作台" }}</h1>
      </div>
      <el-button
        :loading="busy"
        @click="tab === '数据概览' ? refresh() : run(load)"
        >刷新</el-button
      >
    </header>
    <div v-if="!personal" class="tabs">
      <button
        v-for="x in tabs"
        :key="x"
        :class="{ active: x === tab }"
        :disabled="busy"
        @click="switchTab(x)"
      >
        {{ x }}
      </button>
    </div>
    <p v-if="error" role="alert" class="warn">
      {{ error }}，请核对权限、内容或版本后刷新。
    </p>
    <p v-if="busy" role="status">正在处理…</p>
    <fieldset :disabled="busy">
      <template v-if="tab === '数据概览'">
        <section class="bar">
          <button v-for="n in [1, 7, 30]" :key="n" @click="refresh(n)">
            {{ n === 1 ? "今日" : n + " 日" }}
          </button>
          <label
            >开始<input type="date" v-model="filter.start" :max="filter.end"
          /></label>
          <label
            >结束<input type="date" v-model="filter.end" :max="today"
          /></label>
          <select aria-label="分类" v-model="filter.category">
            <option value="">全部分类</option>
            <option v-for="x in choices" :key="x.id" :value="x.id">
              {{ x.name }}
            </option>
          </select>
          <select aria-label="意向" v-model="filter.intent">
            <option value="ALL">全部意向</option>
            <option value="SALE">出售</option>
            <option value="GIFT">赠送</option>
            <option value="EXCHANGE">换物</option>
          </select>
          <select aria-label="社区" v-model="filter.space">
            <option value="">全部社区</option>
            <option v-for="x in spaces" :key="x.id" :value="x.id">
              {{ x.name }}
            </option>
          </select>
          <button class="active" @click="refresh()">应用筛选</button>
          <template v-if="admin"
            ><button
              v-for="fmt in ['csv', 'xlsx']"
              :key="fmt"
              :disabled="stale || !board"
              @click="
                run(() => download(args(), fmt), '确认导出当前筛选的汇总数据？')
              "
            >
              导出 {{ fmt.toUpperCase() }}
            </button></template
          >
        </section>
        <p v-if="stale">条件已改变，请应用筛选。最多 31 天。</p>
        <template v-if="board && !stale">
          <p class="muted">
            {{ board.range.replaceAll("null", "全部") }} · 刷新于
            {{ new Date(board.refreshed).toLocaleString() }}
          </p>
          <section class="strip">
            <strong>当前快照</strong
            ><span v-for="(caption, key) in snapshots" :key="key"
              >{{ caption }} <b>{{ board.snapshot[key] }}</b></span
            >
          </section>
          <section class="cards">
            <template v-for="(caption, key) in metrics" :key="key">
              <article v-if="key in board.current.values">
                <small>{{ caption }}</small><strong>{{
                  board.current.values[key] ?? "样本受限或无数据"
                }}</strong
                ><small>前期 {{ board.previous.values[key] ?? "—" }}</small>
              </article>
            </template>
          </section>
          <section class="pair">
            <article>
              <h3>
                完成趋势
                <button @click="table = !table">
                  {{ table ? "显示图表" : "明细表" }}
                </button>
              </h3>
              <p v-if="!board.current.days.length">暂无可展示的日期分组</p>
              <table v-else-if="table">
                <thead>
                  <tr>
                    <th>日期</th>
                    <th>根数</th>
                    <th>件数</th>
                    <th>出售额</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="x in board.current.days" :key="x.dayKey">
                    <td>{{ x.dayKey }}</td>
                    <td>{{ x.completed }}</td>
                    <td>{{ x.items }}</td>
                    <td>{{ x.amount }}</td>
                  </tr>
                </tbody>
              </table>
              <div
                v-else
                v-for="x in board.current.days"
                :key="x.dayKey"
                class="trend"
              >
                <span>{{ x.dayKey }}</span><meter
                  min="0"
                  :max="peak"
                  :value="x.completed"
                /><b>{{ x.completed }}</b>
              </div>
            </article>
            <article>
              <h3>热门分类 · 预约根数</h3>
              <p v-if="!board.current.popular.length">暂无可展示的分类分组</p>
              <p v-for="x in board.current.popular" :key="x.categoryId">
                <button
                  @click="
                    filter.category = x.categoryId;
                    refresh();
                  "
                >
                  {{ x.name }} · {{ x.reservations }} ›
                </button>
              </p>
              <button
                v-if="filter.category"
                @click="
                  filter.category = '';
                  refresh();
                "
              >
                返回全部分类
              </button>
            </article>
          </section>
          <small
            >按北京时间，浏览与收藏为 UTC
            日桶。前期取相邻等长区间。分类和社区按当前归属，公开分组不足 3
            根不展示。七日转化按发起日观察。积压、注册、举报和需求只统计全站。完成出售额来自快照，平台不处理支付。</small
          >
        </template></template
      >
      <template v-if="tab === '审核待办' && queue"
        ><section class="cards">
          <template v-for="(x, k) in links" :key="k"
            ><article v-if="k in queue">
              <strong>{{ queue[k] }}</strong><button
                v-if="k === 'reports'"
                @click="switchTab('违规举报')"
              >
                违规举报 ›</button
              ><RouterLink v-else :to="x[1]!">{{ x[0] }} ›</RouterLink>
            </article></template
          >
          <article>
            <RouterLink to="/moderation">公开评价治理 ›</RouterLink
            ><small>按原页核查，不推定评价违规</small>
          </article>
        </section></template
      >
      <template v-if="tab === '运行健康' && health">
        <section class="cards">
          <article>
            待重试<strong>{{ health.retry }}</strong>
          </article>
          <article>
            即时连接<strong>{{ health.socket }}</strong>
          </article>
          <article>
            接口平均耗时<strong>{{ health.averageMs ?? "暂无数据" }} ms</strong>
          </article>
          <article>
            发布模型 · {{ health.ai.mode
            }}<strong>{{ health.ai.failures }} / {{ health.ai.calls }}</strong
            >回退 / 尝试
          </article>
        </section>
        <article v-for="key in ['tasks', 'notices']" :key="key">
          <h3>{{ key === "tasks" ? "任务状态" : "通知投递" }}</h3>
          <div class="strip">
            <span v-for="x in health[key]" :key="x.status"
              >{{ statusNames[x.status] || x.status }} {{ x.total }}</span
            ><span v-if="!health[key].length">暂无记录</span>
          </div>
        </article>
        <small>接口、连接和模型计数只覆盖当前后端进程。</small></template
      >
      <template v-if="tab === '内容运营'">
        <article>
          <h3>新建投放</h3>
          <div class="bar">
            <select aria-label="类型" v-model="content.kind">
              <option v-for="(name, k) in kinds" :key="k" :value="k">
                {{ name }}
              </option>
            </select>
            <select aria-label="受众" v-model="content.audience">
              <option v-for="(name, k) in roleNames" :key="k" :value="k">
                {{ name }}
              </option>
            </select>
            <select
              aria-label="定向社区"
              v-model="content.spaceId"
              @change="content.spotId = ''"
            >
              <option value="">不限社区</option>
              <option
                v-for="x in spaces.filter((s) => s.active)"
                :key="x.id"
                :value="x.id"
              >
                {{ x.name }}
              </option>
            </select>
            <template v-if="content.kind === 'EVENT'">
              <select aria-label="活动地点" v-model="content.spotId">
                <option value="">选择社区公共点</option>
                <option
                  v-for="x in spots.filter(
                    (s) => s.active && s.spaceId === content.spaceId,
                  )"
                  :key="x.id"
                  :value="x.id"
                >
                  {{ x.name }}
                </option>
              </select>
              <label
                >人数上限<input
                  type="number"
                  min="1"
                  max="10000"
                  v-model="content.capacity" /></label
            ></template>
            <label v-if="content.kind === 'FEATURE'"
              >商品编号<input
                placeholder="留空发布专题"
                v-model.trim="content.productId"
            /></label>
            <label
              >权重<input
                type="number"
                min="0"
                max="999"
                v-model="content.weight"
            /></label>
            <label
              >生效（北京时间）<input
                type="datetime-local"
                v-model="content.start"
            /></label>
            <label
              >截止<input type="datetime-local" v-model="content.end"
            /></label>
          </div>
          <input
            placeholder="标题"
            maxlength="80"
            v-model.trim="content.title"
          /><textarea
            placeholder="正文，仅填写可公开信息"
            maxlength="1000"
            v-model.trim="content.body"
          ></textarea>
          <details>
            <summary>
              预览 · {{ kinds[content.kind] }} /
              {{ roleNames[content.audience] }}
            </summary>
            <h3>{{ content.title }}</h3>
            <p>{{ content.body }}</p>
            {{ content.start }} 至 {{ content.end }}
          </details>
          <button
            class="active"
            :disabled="
              !content.body ||
              !content.title ||
              !content.start ||
              !content.end ||
              content.start >= content.end ||
              (content.kind === 'EVENT' && !content.spotId)
            "
            @click="save"
          >
            保存草稿
          </button>
        </article>
        <div class="bar">
          <button
            v-for="a in ['PUBLISH', 'WITHDRAW']"
            :key="a"
            :disabled="!selected.length"
            @click="batch(selected, a)"
          >
            批量{{ labels[a] }}（{{ selected.length }}）
          </button>
        </div>
        <p v-for="(msg, i) in feedback" :key="i" role="status">{{ msg }}</p>
        <article v-for="x in list" :key="x.id">
          <label
            ><input type="checkbox" v-model="chosen" :value="x.id" />
            {{ kinds[x.kind] }} · {{ labels[x.state] }} ·
            {{ labels[x.phase] }}</label
          >
          <h3>{{ x.title }}</h3>
          <p>{{ x.body }}</p>
          <small
            >{{ roleNames[x.audience] }} · 社区 {{ x.spaceId || "不限" }} · 权重
            {{ x.weight }} · 商品 {{ x.productId || "无" }} · {{ x.starts }} 至
            {{ x.ends }}</small
          >
          <button v-if="x.state === 'LIVE'" @click="batch([x], 'WITHDRAW')">
            撤回</button
          ><button
            v-else-if="x.phase !== 'EXPIRED'"
            @click="batch([x], 'PUBLISH')"
          >
            发布
          </button>
        </article>
      </template>
      <template v-if="tab === '分类维护' && catalog"
        ><article>
          <h3>{{ cat.id ? "调整分类" : "新增分类" }}</h3>
          <div class="bar">
            <input
              placeholder="分类名称"
              maxlength="80"
              v-model.trim="cat.name"
            />
            <select v-model="cat.parentId" aria-label="上级分类">
              <option value="">顶级分类</option>
              <option
                v-for="x in catalog.nodes"
                :key="x.id"
                :disabled="x.id === cat.id || !x.active"
                :value="x.id"
              >
                {{ x.name }}
              </option>
            </select>
            <label
              >排序<input
                type="number"
                min="0"
                max="99999"
                v-model="cat.sortOrder"
            /></label>
            <label><input type="checkbox" v-model="cat.active" />启用</label>
            <button
              class="active"
              :disabled="!cat.name"
              @click="changeCategory"
            >
              预览并确认</button
            ><button @click="choose()">新增</button>
          </div>
        </article>
        <section class="cards">
          <article v-for="x in catalog.nodes" :key="x.id">
            <small
              >{{
                x.parentId
                  ? catalog.nodes.find((n: Row) => n.id === x.parentId)?.name
                  : "顶级"
              }}
              / {{ x.active ? "启用" : "停用" }} · {{ x.sortOrder }}</small
            ><button @click="choose({ ...x, parentId: x.parentId || '' })">
              {{ x.name }}
            </button>
          </article>
        </section></template
      >
      <template v-if="personal || tab === '违规举报'">
        <article v-for="x in list" :key="x.id">
          <small>回执 {{ x.id }} · {{ labels[x.state] }}</small>
          <h3>
            <RouterLink
              :to="
                x.productId
                  ? '/products/' + x.productId
                  : '/people/' + x.subject
              "
              >{{
                x.productId ? "商品 " + x.productId : "用户 " + x.subject
              }}</RouterLink
            >
          </h3>
          <p v-if="x.reason">举报内容 · {{ x.reason }}</p>
          <p v-if="x.decision">处理意见 · {{ x.decision }}</p>
          <p v-if="x.appeal">复核理由 · {{ x.appeal }}</p>
          <p v-if="x.finalNote">复核结果 · {{ x.finalNote }}</p>
          <button
            v-if="personal && x.state === 'CLOSED' && !x.appeal"
            @click="decide(x, 'APPEAL')"
          >
            申请复核
          </button>
          <template v-if="!personal"
            ><button v-if="x.state !== 'CLAIMED'" @click="decide(x, 'CLAIM')">
              领取
            </button>
            <template v-if="x.owned"
              ><button @click="decide(x, 'TRANSFER')">转交</button
              ><button @click="decide(x, 'DECIDE')">
                提交处理意见
              </button></template
            ></template
          >
        </article></template
      >
      <template v-if="personal || ['违规举报', '内容运营'].includes(tab)"
        ><p v-if="!busy && !error && !list.length">暂无记录</p>
        <button :disabled="!page" @click="switchTab(tab, page - 1)">
          上一页
        </button>
        {{ page + 1 }}
        <button :disabled="list.length < 20" @click="switchTab(tab, page + 1)">
          下一页
        </button></template
      >
    </fieldset>
  </div>
</template>
<style scoped>
.ops {
  color: #203b34;
  overflow-wrap: anywhere;
  min-width: 0;
}
fieldset {
  padding: 0;
  border: none;
  margin: 0;
  min-width: 0;
}
header,
.tabs,
.bar,
.strip,
.trend {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
header {
  justify-content: space-between;
}
h1,
h3 {
  margin: 8px 0;
}
button,
input,
select,
textarea {
  max-width: 100%;
  font: inherit;
  color: inherit;
  background: white;
  border: 1px solid #cfddd7;
  border-radius: 10px;
  padding: 10px;
  min-height: 42px;
  box-sizing: border-box;
}
input[type="checkbox"] {
  min-height: 0;
}
select,
button,
summary {
  cursor: pointer;
}
button:hover,
.active {
  background: #136750;
  color: white;
}
button:disabled {
  opacity: 0.55;
  cursor: default;
}
textarea {
  width: 100%;
  display: block;
  margin: 10px 0;
  min-height: 100px;
}
label {
  display: grid;
  gap: 4px;
  max-width: 100%;
  font-size: 14px;
}
label:has(input[type="checkbox"]) {
  display: inline-block;
}
.cards,
.pair {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 185px), 1fr));
  gap: 12px;
  margin: 16px 0;
}
.pair {
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 380px), 1fr));
}
article,
.strip,
.bar {
  background: #fff;
  padding: 16px;
  border: 1px solid #dde7e0;
  border-radius: 16px;
  min-width: 0;
}
article,
.bar,
details {
  margin-block: 12px;
}
.cards article {
  margin: 0;
  display: grid;
  gap: 8px;
}
.strip {
  background: #fff3de;
}
article strong {
  display: block;
  font-size: 22px;
  color: #10634d;
  font-variant-numeric: tabular-nums;
}
small,
.muted {
  display: block;
  color: #546f67;
  line-height: 1.7;
}
.warn {
  color: #983918;
}
meter {
  flex: 1;
  min-width: 40px;
  height: 24px;
}
table {
  width: 100%;
  font-size: 14px;
  text-align: left;
  table-layout: fixed;
}
p {
  white-space: pre-wrap;
}
</style>
