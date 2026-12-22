<script setup lang="ts">
import IntentHelp from "../components/IntentHelp.vue";
import { ref, computed, onMounted, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, getSessionVersion } from "../core/api";

import { errorText, conditions } from "../core/display";
import type { Category } from "../core/models";
import ContactLink from "./ContactLink.vue";
import { validSet, filterCards } from "../core/swap";
const route = useRoute(),
  router = useRouter();
type Item = {
  id: string;
  title: string;
  conditionCode: string;
  defects: string;
  exchangeTerms: string;
  deliveryMode: string;
};
type Card = {
  peer: string;
  give: string[];
  take: string[];
  reason: string;
  score: number;
  mutual: boolean;
  saved: boolean;
  mode: string;
  fingerprint: string;
};
const busy = ref(false),
  error = ref(""),
  mine = ref<Item[]>([]),
  other = ref<Item[]>([]),
  peer = ref(""),
  cards = ref<Card[]>([]),
  cats = ref<Category[]>([]);
const wish = ref({
  products: [] as string[],
  categories: [] as string[],
  keywords: "",
  prefer: "",
  area: "",
  minimum: 0,
  mode: "ANY",
  count: 1,
  combine: true,
  whole: false,
  enabled: true,
  subscribe: false,
  demand: null as string | null,
  revision: 0,
});
const give = ref<string[]>([]),
  take = ref<string[]>([]),
  pref = ref("ANY"),
  hours = ref(24),
  note = ref("请核对双方物品和交付方式。"),
  previous = ref<string | null>(null);
const tab = ref("all"),
  next = ref(""),
  cursor = ref("0"),
  more = ref([false, false]),
  editor = ref<HTMLElement>();
const totals = ref<{ trades: number; pieces: number }>();
const base = "/api/my/swaps";
const choices = computed(() => filterCards(cards.value, tab.value));
const methods: [string, string][] = [
  ["ANY", "协商"],
  ["MEET", "面交"],
  ["MAIL", "邮寄"],
];
const quality = [
  "不限",
  conditions.POOR,
  conditions.FAIR,
  conditions.GOOD,
  conditions.LIKE_NEW,
  conditions.NEW,
];
function flatten(items: Category[]): Category[] {
  return items.flatMap((x) => [x, ...flatten(x.children || [])]);
}
async function run(task: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    await task();
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
async function stock(index: number, reset = false) {
  const list = index ? other : mine;
  const before = reset ? "" : list.value.at(-1)?.id;
  const data = await api<Item[]>(
    base +
      "/stock?" +
      new URLSearchParams({
        ...(index ? { seller: peer.value } : {}),
        ...(before ? { before } : {}),
      }),
  );
  more.value[index] = data.length > 20;
  list.value = [...(reset ? [] : list.value), ...data.slice(0, 20)];
}
async function load(after = "0") {
  const page = await api<{ cards: Card[]; next: string | number }>(
    base + "?after=" + after,
  );
  cards.value = page.cards;
  next.value = String(page.next);
  cursor.value = after;
}
async function start(id: string, a: string[], b: string[], mode = "ANY") {
  peer.value = id;
  give.value = [];
  take.value = [];
  other.value = [];
  pref.value = mode;
  await stock(1, true);
  for (const [index, selected] of [a, b].entries()) {
    const list = index ? other : mine;
    while (
      more.value[index] &&
      selected.some(
        (id) => !list.value.some((x) => String(x.id) === String(id)),
      )
    )
      await stock(index);
    const visible = selected.filter((id) =>
      list.value.some((x) => String(x.id) === String(id)),
    );
    if (visible.length !== selected.length)
      error.value = "部分商品已失效，请重新核对清单";
    if (index) take.value = visible;
    else give.value = visible;
  }
  editor.value?.focus();
}
onMounted(() =>
  run(async () => {
    const version = getSessionVersion();
    totals.value = await api(base + "/totals");
    await stock(0, true);
    cats.value = flatten(await api<Category[]>("/api/categories/tree"));
    const saved = await api<typeof wish.value | null>(base + "/wish");
    if (version !== getSessionVersion()) return;
    if (saved) wish.value = saved;
    if (route.query.demand) wish.value.demand = String(route.query.demand);
    await load();
    if (route.query.counter) {
      const old = await api<{
        id: string;
        proposerId: string;
        snapshots: { side: string; productId: string }[];
        preference: string;
      }>("/api/exchanges/" + route.query.counter);
      previous.value = old.id;
      const ids = (side: string) =>
        old.snapshots.filter((s) => s.side === side).map((s) => s.productId);
      await start(
        old.proposerId,
        ids("TARGET"),
        ids("OFFERED"),
        old.preference,
      );
    } else if (route.query.peer)
      await start(
        String(route.query.peer),
        [],
        route.query.take ? [String(route.query.take)] : [],
      );
  }),
);
function save() {
  run(async () => {
    wish.value = await api<typeof wish.value>(
      base + "/wish",
      "POST",
      wish.value,
    );
    await load();
    ElMessage.success("换物条件已保存");
  });
}
function feedback(c: Card, action: string) {
  run(async () => {
    await api(
      base + "/" + c.fingerprint + "/" + action + "?after=" + cursor.value,
      "POST",
    );
    await load(cursor.value);
  });
}
let key = crypto.randomUUID();
watch(
  [give, take, hours, note, pref, peer],
  () => {
    key = crypto.randomUUID();
  },
  { deep: true },
);
function submit() {
  run(async () => {
    if (!validSet(give.value, take.value)) return;
    try {
      await ElMessageBox.confirm(
        "发送后由对方确认。整组接受前不会占用商品。",
        "提交换物提案",
      );
    } catch {
      return;
    }
    const id = await api<string>("/api/exchanges/sets", "POST", {
      give: give.value,
      take: take.value,
      preference: pref.value,
      hours: hours.value,
      previous: previous.value,
      message: note.value,
      key,
    });
    await router.push("/exchanges/" + id);
  });
}
</script>
<template>
  <section class="swap panel" v-loading="busy">
    <h2>换物中心</h2>
    <p v-if="totals">
      已完成 {{ totals.trades }} 笔换物 · 双方共流转 {{ totals.pieces }} 件
    </p>
    <el-alert v-if="error" :title="error" type="error" @close="error = ''" />
    <details :open="!wish.revision || !!route.query.demand">
      <summary>我能提供 · 我想得到</summary>
      <IntentHelp swap @wish="(v) => Object.assign(wish, v)" />
      <el-form label-position="top" @submit.prevent="save">
        <el-form-item label="可提供的交换商品，最多五件">
          <el-select
            multiple
            filterable
            clearable
            :multiple-limit="5"
            v-model="wish.products"
            ><el-option
              v-for="p in mine"
              :key="p.id"
              :value="p.id"
              :label="p.title"
          /></el-select>
          <el-button v-if="more[0]" @click="run(() => stock(0))"
            >加载更多商品</el-button
          >
          <RouterLink to="/my/products">发布或调整可交换物品</RouterLink>
        </el-form-item>
        <div class="pair">
          <el-form-item label="想得到的分类（可任选其一）"
            ><el-select
              v-model="wish.categories"
              multiple
              filterable
              clearable
              :multiple-limit="10"
              ><el-option
                v-for="c in cats"
                :key="c.id"
                :value="c.id"
                :label="c.name" /></el-select
          ></el-form-item>
          <el-form-item label="标题关键词（逗号分隔，命中其一）"
            ><el-input v-model="wish.keywords" maxlength="120"
          /></el-form-item>
          <el-form-item label="最低成色"
            ><el-select v-model="wish.minimum"
              ><el-option
                v-for="(v, i) in quality"
                :key="i"
                :value="i"
                :label="v" /></el-select
          ></el-form-item>
          <el-form-item label="可接受城市代码（逗号分隔）"
            ><el-input
              v-model="wish.area"
              maxlength="120"
              placeholder="留空不限"
          /></el-form-item>
          <el-form-item label="交付方式"
            ><el-select v-model="wish.mode"
              ><el-option
                v-for="m in methods"
                :value="m[0]"
                :label="m[1]"
                :key="m[0]" /></el-select
          ></el-form-item>
          <el-form-item label="期望收到件数"
            ><el-input-number v-model="wish.count" :min="1" :max="5"
          /></el-form-item>
          <el-form-item label="偏好词（只影响排序）"
            ><el-input v-model="wish.prefer" maxlength="120"
          /></el-form-item>
          <el-form-item v-if="wish.demand" label="关联本人已发布的求换"
            ><el-input v-model="wish.demand" readonly /><el-button
              @click="wish.demand = null"
              >解除关联</el-button
            ></el-form-item
          >
        </div>
        <p class="muted">
          分类和关键词至少填一项。已填写的筛选条件需同时满足。关联求换后请手动核对条件，需求改版或到期后需重新保存。
        </p>
        <div class="button-row">
          <el-checkbox v-model="wish.combine">允许多件组合</el-checkbox
          ><el-checkbox v-model="wish.whole">我提供的必须整组交换</el-checkbox>
          <el-checkbox v-model="wish.enabled">开启匹配</el-checkbox
          ><el-checkbox v-model="wish.subscribe">订阅站内提醒</el-checkbox>
          <el-button type="primary" native-type="submit" :disabled="busy"
            >保存条件</el-button
          >
        </div></el-form
      >
    </details>
    <div ref="editor" tabindex="-1" v-if="peer">
      <h3>{{ previous ? "调整组合，提交新版本" : "双方清单" }}</h3>
      <div class="pair">
        <section v-for="(list, i) in [mine, other]" :key="i">
          <h4>
            {{ i ? "我想得到" : "我能提供" }} ·
            {{ i ? take.length : give.length }} / 5
          </h4>
          <el-checkbox-group
            :model-value="i ? take : give"
            :max="5"
            @change="
              (v: unknown[]) => {
                if (i) take = v.map(String);
                else give = v.map(String);
              }
            "
          >
            <div v-for="p in list" :key="p.id" class="piece">
              <el-checkbox :value="p.id">{{ p.title }}</el-checkbox>
              <p>
                {{ conditions[p.conditionCode] || "未注明" }} ·
                {{ p.defects || "未填写缺陷" }} ·
                {{ p.exchangeTerms }}
              </p>
            </div> </el-checkbox-group
          ><el-button v-if="more[i]" @click="run(() => stock(i))"
            >加载更多</el-button
          >
          <p v-if="!list.length">暂无可交换商品</p>
        </section>
      </div>
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item label="交付偏好"
          ><el-select v-model="pref"
            ><el-option
              v-for="m in methods"
              :key="m[0]"
              :label="m[1]"
              :value="m[0]" /></el-select
        ></el-form-item>
        <el-form-item label="有效小时"
          ><el-input-number v-model="hours" :min="1" :max="72"
        /></el-form-item>
        <el-form-item label="换物附言"
          ><el-input type="textarea" v-model="note" maxlength="2000"
        /></el-form-item>
        <el-button
          native-type="submit"
          type="primary"
          :disabled="busy || !validSet(give, take) || !note.trim()"
          >提交换物提案</el-button
        >
      </el-form>
    </div>
    <template v-if="!previous">
      <h3>匹配建议</h3>
      <el-select v-model="tab" aria-label="匹配筛选"
        ><el-option value="all" label="全部建议" /><el-option
          value="both"
          label="双向匹配" /><el-option
          value="one"
          label="可能符合的需求" /><el-option value="saved" label="稍后再看"
      /></el-select>
      <p v-if="!choices.length">
        暂无符合条件的建议，可展开上方条件调整后重新保存。
      </p>
      <article v-for="c in choices" :key="c.fingerprint" class="piece">
        <strong
          >{{ c.mutual ? "双向匹配" : "可能符合的需求" }} · 规则分
          {{ c.score }}</strong
        >
        <p>{{ c.reason }}</p>
        <div class="button-row">
          <el-button @click="run(() => start(c.peer, c.give, c.take, c.mode))"
            >选择组合及替代品</el-button
          >
          <el-button @click="feedback(c, c.saved ? 'OPEN' : 'SAVE')">{{
            c.saved ? "取消收藏" : "稍后再看"
          }}</el-button>
          <el-button @click="feedback(c, 'IGNORE')">忽略此组合</el-button>
          <ContactLink :peer="c.peer" />
        </div>
      </article>
      <el-button v-if="next !== '0'" @click="run(() => load(next))"
        >下一批候选</el-button
      >
      <el-button v-if="cursor !== '0'" @click="run(() => load())"
        >返回首批</el-button
      >
    </template>
  </section>
</template>
<style scoped>
.swap {
  overflow-wrap: anywhere;
  margin-bottom: 18px;
}
.pair {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 260px), 1fr));
  gap: 0 18px;
}
.pair > * {
  min-width: 0;
}
.piece {
  padding: 12px 0;
  border-bottom: 1px solid var(--el-border-color-light);
}
summary {
  cursor: pointer;
  font-weight: 600;
  padding: 12px 0;
}
.swap :deep(.el-checkbox) {
  white-space: normal;
  height: auto;
  max-width: 100%;
}
.swap :deep(.el-button) {
  margin: 4px 0;
  max-width: 100%;
}
</style>
