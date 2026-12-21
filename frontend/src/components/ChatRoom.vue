<script setup lang="ts">
import OfferCard from "./OfferCard.vue";
import OfferDialog from "./OfferDialog.vue";
import { ref, computed, onMounted, onBeforeUnmount, nextTick } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  api,
  asId,
  query,
  parseResponse,
  getSessionVersion,
} from "../core/api";
import { intentLabel, conditions, statuses, tradePrice } from "../core/display";
import type { Product } from "../core/models";
import { auth } from "../core/auth";
import {
  base,
  drafts,
  pending,
  quick,
  chatError,
  ordered,
  sendKey,
  validPhoto,
  validText,
  risk,
  moment,
  delivery,
  messageLabel,
  myPrefs,
  cancel,
  upload,
  type Peer,
  type Msg,
  type Job,
} from "../core/chat";
import { ElMessage, ElMessageBox } from "element-plus";
import PersonLink from "./PersonLink.vue";
import ChatPicker from "./ChatPicker.vue";
import ChatImage from "./ChatImage.vue";
import SecureImage from "./SecureImage.vue";

const props = defineProps<{ peer: string }>(),
  emit = defineEmits(["search"]);
const route = useRoute(),
  router = useRouter(),
  peer = props.peer,
  me = auth.user!.id,
  version = getSessionVersion();
const path = base + "/peers/" + peer,
  key = me + ":" + peer,
  rows = ref<Msg[]>([]),
  person = ref<Peer>(),
  product = ref<Product>();
const trade = ref(String(route.query.trade || "")),
  context = ref(String(route.query.product || "")),
  quote = ref<Msg>(),
  scroller = ref<HTMLElement>(),
  focused = ref(Number(route.query.at || window.history.state?.chatAt) || 0);
const error = ref(""),
  picker = ref(false),
  tools = ref(""),
  sending = ref(false),
  hasOlder = ref(false),
  newer = ref(false),
  history = ref(!!focused.value),
  loading = ref(false),
  info = ref(false);
const text = computed({
  get: () => drafts[key] || "",
  set: (v) => (drafts[key] = v),
});
const jobs = computed(() => pending[key] || []);
const activeTrade = computed(() =>
  person.value?.trades.find((t) => t.id === trade.value),
);
const previews = ref<{ file: File; url: string }[]>([]),
  selected = ref<Msg[]>([]),
  report = ref(false),
  reason = ref(""),
  category = ref("SPAM"),
  alsoBlock = ref(false),
  reportBusy = ref(false);
const input = ref<HTMLInputElement>();
let dead = false,
  syncing = false,
  refresh = false,
  atBottom = true,
  requested = 0,
  delivered = 0;
const active = () => !dead && getSessionVersion() === version;
let longPress = 0;
function startPress(m: Msg) {
  clearTimeout(longPress);
  longPress = window.setTimeout(() => toggle(m), 560);
}
function stopPress() {
  clearTimeout(longPress);
}
let resize: ResizeObserver | undefined;
function resized() {
  if (atBottom && !history.value) {
    bottom();
    void ack();
  }
}
function near() {
  const el = scroller.value;
  return !!el && el.scrollHeight - el.scrollTop - el.clientHeight < 45;
}
let lastScrollTop = 0;
function bottom() {
  const el = scroller.value;
  if (el) {
    el.scrollTop = el.scrollHeight;
    lastScrollTop = el.scrollTop;
  }
  atBottom = true;
  newer.value = false;
}
function summary(m: Msg) {
  return m.recalled
    ? "原消息已撤回"
    : messageLabel(m.kind, m.body)?.slice(0, 90);
}
function card(m: Msg) {
  return parseResponse(String(m.card)) as {
    id: string;
    title: string;
    price: number;
    quality: string;
    area: string;
    intent: string;
    sellerId: string;
  };
}
function gap(m: Msg, i: number) {
  return (
    !i || Date.parse(m.sent) - Date.parse(rows.value[i - 1]!.sent) > 300000
  );
}
const fetchRows = (before?: number, after?: number) =>
  api<Msg[]>(path + "/messages" + query({ before, after }));
async function ack() {
  if (!active() || !person.value || !rows.value.length || history.value) return;
  const seq = rows.value.at(-1)!.seq;
  const read = near() && !document.hidden && document.hasFocus();
  if (
    seq <= 0 ||
    seq < person.value.latest ||
    seq <= (read ? Math.max(requested, person.value.seen) : delivered)
  )
    return;
  if (read) requested = seq;
  delivered = seq;
  try {
    await api(base + "/receipts", "PUT", [{ peer, seq, read }]);
    if (active()) window.dispatchEvent(new Event("nt-notice-read"));
  } catch {
    if (active()) {
      requested = 0;
      delivered = 0;
    }
  }
}
async function sync() {
  if (!active()) return;
  if (syncing || loading.value) {
    refresh = true;
    return;
  }
  syncing = true;
  try {
    const [state, batch] = await Promise.all([api<Peer>(path), fetchRows()]);
    if (!active()) return;
    const oldLatest = rows.value.at(-1)?.seq || 0,
      follow = atBottom && !history.value;
    person.value = state;
    error.value = "";
    // Revalidate loaded pages too. A recall can affect older rows and quote summaries.
    const first = rows.value[0]?.seq;
    const incoming = batch.length ? Math.min(...batch.map((m) => m.seq)) : 0;
    const visible: Msg[] = [];
    for (let end = oldLatest; first && end >= first && end > 0; end -= 40) {
      if (end - 39 >= incoming) continue;
      const page = await fetchRows(end + 1);
      if (!active()) return;
      visible.push(...page.filter((m) => m.seq >= first));
    }
    if (history.value || !follow) {
      newer.value = state.latest > oldLatest;
      rows.value = ordered(rows.value, [
        ...visible,
        ...batch.filter((m) => m.seq <= oldLatest),
      ]);
    } else {
      const previous =
        oldLatest &&
        batch.length &&
        Math.min(...batch.map((m) => m.seq)) > oldLatest + 1
          ? []
          : ordered(rows.value, visible);
      rows.value = ordered(previous, batch).slice(-160);
    }
    hasOlder.value = (rows.value[0]?.seq || 1) > 1;
    if (quote.value) {
      const updated = rows.value.find((m) => m.seq === quote.value?.seq);
      if (updated?.recalled) quote.value = undefined;
    }
    if (selected.value.length)
      selected.value = selected.value.filter(
        (m) => !rows.value.find((x) => x.seq === m.seq)?.recalled,
      );
    await nextTick();
    if (follow) bottom();
    void ack();
  } catch (e) {
    if (active()) error.value = chatError(e);
  } finally {
    syncing = false;
    if (refresh && active()) {
      refresh = false;
      void sync();
    }
  }
}
async function older() {
  const el = scroller.value,
    first = rows.value[0];
  if (!first || !el || loading.value || syncing || !hasOlder.value) return;
  loading.value = true;
  const prev = el.scrollHeight;
  const anchor = document.getElementById("im-" + first.seq),
    offset = anchor?.getBoundingClientRect().top;
  try {
    const old = await fetchRows(first.seq);
    if (!active()) return;
    const expanded = ordered(old, rows.value);
    if (expanded.length > 160) history.value = true;
    rows.value = expanded.slice(0, 160);
    hasOlder.value = (rows.value[0]?.seq || 1) > 1;
    await nextTick();
    el.scrollTop +=
      anchor && offset !== undefined
        ? anchor.getBoundingClientRect().top - offset
        : el.scrollHeight - prev;
    atBottom = false;
  } catch (e) {
    error.value = chatError(e);
  } finally {
    loading.value = false;
    if (refresh) void sync();
  }
}
function scroll() {
  const el = scroller.value;
  if (!el || history.value || loading.value) return;
  // Image decoding and textarea autosizing can change height without user scrolling.
  if (near()) atBottom = true;
  else if (el.scrollTop < lastScrollTop) atBottom = false;
  else if (atBottom) bottom();
  lastScrollTop = el.scrollTop;
  if (el.scrollTop === 0 && !focused.value && !atBottom) void older();
  if (atBottom && !history.value) {
    if (newer.value) latest();
    else void ack();
  }
}
async function goTo(seq: number) {
  if (loading.value) return;
  loading.value = true;
  history.value = true;
  focused.value = seq;
  try {
    const data = await fetchRows(seq + 15);
    if (!active()) return;
    rows.value = ordered([], data);
    hasOlder.value = (rows.value[0]?.seq || 1) > 1;
    await nextTick();
    document.getElementById("im-" + seq)?.scrollIntoView({ block: "center" });
  } catch (e) {
    error.value = chatError(e);
  } finally {
    loading.value = false;
    if (refresh) void sync();
  }
}
function latest() {
  window.history.replaceState({ ...window.history.state, chatAt: 0 }, "");
  history.value = false;
  focused.value = 0;
  atBottom = true;
  rows.value = [];
  void sync();
}
async function flag(name: "pinned" | "muted" | "hidden") {
  if (!person.value) return;
  try {
    await api(path + query({ flag: name, on: !person.value[name] }), "PUT");
    if (name === "hidden" && !person.value.hidden) await router.push("/chat");
    else await sync();
  } catch (e) {
    error.value = chatError(e);
  }
}
async function toggleBlock() {
  const on = !person.value?.blocked;
  if (
    !(await ElMessageBox.confirm(
      on
        ? "将停止双方私聊和关注。已有交易仍需继续处理。"
        : "解除后将按最新私聊设置判断。",
      on ? "拉黑对方" : "解除拉黑",
    ).catch(() => false))
  )
    return;
  try {
    await api(base + "/blocks/" + peer + query({ on }), "PUT");
    await sync();
    info.value = false;
  } catch (e) {
    error.value = chatError(e);
  }
}
async function recall(m: Msg) {
  if (
    !(await ElMessageBox.confirm(
      "仅可撤回两分钟内发送的消息，已留存的举证或举报材料不受影响。",
      "撤回消息",
    ).catch(() => false))
  )
    return;
  try {
    await api(path + "/recall/" + m.seq, "PUT");
    await sync();
  } catch (e) {
    ElMessage.warning(chatError(e));
  }
}
function drop(j: Job) {
  const q = pending[key];
  if (q) pending[key] = q.filter((x) => x.request !== j.request);
}
async function submit(j: Job) {
  if (!active()) return;
  j.error = undefined;
  try {
    if (j.file) await upload(peer, j);
    else await api(path + "/messages", "POST", j);
    if (version !== getSessionVersion()) return;
    drop(j);
    if (active()) {
      history.value = false;
      focused.value = 0;
      atBottom = true;
      await sync();
      window.dispatchEvent(new Event("nt-chat"));
    }
  } catch (e) {
    if (version === getSessionVersion()) j.error = chatError(e);
  }
}
async function send(cardId?: string) {
  if (!person.value?.canSend || sending.value) return;
  if (!cardId && !validText(text.value) && !previews.value.length) return;
  if (!cardId && text.value && !validText(text.value))
    return ElMessage.warning("文字不能为空，最多2000字");
  const batch: Partial<Job>[] = [];
  if (cardId) {
    batch.push({ productId: cardId, card: true });
    picker.value = false;
  } else {
    if (text.value) batch.push({ body: text.value });
    batch.push(...previews.value.map((x) => ({ file: x.file })));
    text.value = "";
    clearFiles();
  }
  tools.value = "";
  sending.value = true;
  const quoted = quote.value?.seq;
  quote.value = undefined;
  try {
    for (const data of batch) {
      if (version !== getSessionVersion()) break;
      const job: Job = {
        request: crypto.randomUUID(),
        productId: !trade.value ? context.value || undefined : undefined,
        tradeId: !cardId ? trade.value || undefined : undefined,
        quote: quoted,
        ...data,
      };
      pending[key] ??= [];
      pending[key]!.push(job);
      await submit(pending[key]!.find((x) => x.request === job.request)!);
    }
  } finally {
    sending.value = false;
  }
}
function keypress(e: KeyboardEvent) {
  if (sendKey(e)) {
    e.preventDefault();
    void send();
  }
}
function files(list?: FileList | null) {
  if (!list || !person.value?.canImage) return;
  for (const file of Array.from(list)) {
    if (!validPhoto(file)) {
      ElMessage.warning("请选择 4 MB 内的 PNG 或 JPEG 图片");
      continue;
    }
    if (previews.value.length >= 5) break;
    previews.value.push({ file, url: URL.createObjectURL(file) });
  }
  if (input.value) input.value.value = "";
}
function clearFiles() {
  for (const x of previews.value) URL.revokeObjectURL(x.url);
  previews.value = [];
}
function remove(i: number) {
  const x = previews.value.splice(i, 1)[0];
  if (x) URL.revokeObjectURL(x.url);
}
function toggle(m: Msg) {
  const i = selected.value.findIndex((x) => x.seq === m.seq);
  if (i >= 0) selected.value.splice(i, 1);
  else if (selected.value.length < 20) selected.value.push(m);
}
async function submitReport() {
  if (
    reportBusy.value ||
    !(await ElMessageBox.confirm(
      "仅提交选定的消息及其附件，平台将保留举报快照。",
      "确认举报",
    ).catch(() => false))
  )
    return;
  reportBusy.value = true;
  try {
    await api(base + "/reports", "POST", {
      peer,
      sequences: selected.value.map((m) => m.seq),
      reason: reason.value,
      category: category.value,
      block: alsoBlock.value,
    });
    report.value = false;
    selected.value = [];
    reason.value = "";
    ElMessage.success("已提交，可在我的举报查看进度");
    await sync();
  } catch (e) {
    ElMessage.warning(chatError(e));
  } finally {
    reportBusy.value = false;
  }
}
function remember(m: Msg) {
  window.history.replaceState({ ...window.history.state, chatAt: m.seq }, "");
}
const recent = (sent: string) =>
  Date.now() - Date.parse(/(Z|[+-]\d\d:\d\d)$/.test(sent) ? sent : sent + "Z") <
  120000;
function view() {
  if (!document.hidden) void sync();
}
onMounted(async () => {
  resize = new ResizeObserver(resized);
  if (scroller.value) resize.observe(scroller.value);
  window.addEventListener("nt-chat", sync);
  window.addEventListener("focus", view);
  document.addEventListener("visibilitychange", view);
  if (context.value)
    api<Product>("/api/products/" + asId(context.value))
      .then((r) => (product.value = r))
      .catch(() => {
        context.value = "";
        ElMessage.warning("关联商品当前不可用");
      });
  await sync();
  if (focused.value) await goTo(focused.value);
});
onBeforeUnmount(() => {
  dead = true;
  resize?.disconnect();
  stopPress();
  clearFiles();
  window.removeEventListener("nt-chat", sync);
  window.removeEventListener("focus", view);
  document.removeEventListener("visibilitychange", view);
});
</script>
<template>
  <section
    class="im-room"
    @dragover.prevent
    @drop.prevent="files($event.dataTransfer?.files)"
  >
    <header v-if="person" class="im-between">
      <RouterLink class="im-back" to="/chat" aria-label="返回会话列表"
        >‹ 会话</RouterLink
      >
      <div class="im-expand">
        <PersonLink :id="peer" :fallback="person.name" />
      </div>
      <button class="im-link" @click="emit('search')">查记录</button>
      <button class="im-link" v-if="person.id" @click="info = true">
        会话设置
      </button>
    </header>
    <div v-if="error" class="im-line">
      <span>{{ error }}</span><el-button @click="sync">重试</el-button>
    </div>
    <div v-if="product && context && !trade" class="im-context im-between">
      <RouterLink :to="'/products/' + product.id" class="im-ellipsis"
        >正在咨询 · {{ product.title }}
        {{ tradePrice(product.price, product.intentType) }}</RouterLink
      >
      <button
        class="im-link"
        :disabled="sending || !person?.canSend"
        @click="send(product.id)"
      >
        发送商品
      </button>
      <button class="im-link" @click="context = ''">移除</button>
    </div>
    <div v-if="trade" class="im-between im-context">
      <RouterLink :to="'/trades/' + trade" class="im-ellipsis"
        >关联预约 {{ trade.slice(-6) }} ·
        {{ activeTrade ? statuses[activeTrade.status] : "核对中" }}</RouterLink
      ><button class="im-link" @click="trade = ''">解除关联</button>
    </div>
    <div
      class="im-scroll im-stream"
      @load.capture="resized"
      ref="scroller"
      @scroll.passive="scroll"
      tabindex="0"
      aria-label="消息记录"
    >
      <div v-if="!rows.length && person" class="im-empty">
        从物品成色、交接方式聊起。请勿发送验证码或私下转账。
      </div>
      <button
        v-if="hasOlder"
        class="im-link im-center"
        :disabled="loading"
        @click="older"
      >
        加载更早的消息
      </button>
      <template v-for="(m, i) in rows" :key="m.id">
        <time class="im-center" v-if="gap(m, i)">{{ moment(m.sent) }}</time>
        <article :id="'im-' + m.seq" :class="{ spot: focused === m.seq }">
          <div v-if="m.recalled" class="im-center">
            {{ m.authorId === me ? "你" : "对方" }}撤回了一条消息
          </div>
          <OfferCard v-else-if="m.dealId" :m="m" :peer="peer" />
          <div v-else-if="m.demandId" class="im-center">
            <RouterLink :to="'/demands/' + m.demandId"
              >求购与求换 · 查看响应 ›</RouterLink
            >
          </div>
          <div v-else-if="m.kind === 'SYSTEM'" class="im-center">
            <RouterLink
              :to="
                m.body?.match(/^EXCHANGE_[A-Z_]+:(\d+):[1-5]:[1-5]$/)
                  ? '/exchanges/' + m.body.split(':')[1]
                  : m.tradeId
                    ? '/trades/' + m.tradeId
                    : '/exchanges'
              "
              >交易进度 · {{ summary(m) }} ›</RouterLink
            >
          </div>
          <div
            v-else
            class="im-msg"
            @touchstart.passive="startPress(m)"
            @touchmove.passive="stopPress"
            @touchend="stopPress"
            @touchcancel="stopPress"
            :class="{ mine: m.authorId === me }"
          >
            <PersonLink :id="m.authorId!" only />
            <div class="im-body">
              <button v-if="m.quote" class="im-quoted" @click="goTo(m.quote)">
                {{ m.quotedById === me ? "我" : person?.name }} · {{ m.quoted }}
              </button>
              <div class="im-bubble" v-if="m.kind === 'TEXT'">{{ m.body }}</div>
              <ChatImage v-else-if="m.kind === 'IMAGE'" :id="m.id" />
              <div v-else-if="m.kind === 'PRODUCT'" class="im-product">
                <template v-if="m.liveId && m.card">
                  <RouterLink
                    :to="'/products/' + m.liveId"
                    @click="remember(m)"
                  >
                    <SecureImage
                      v-if="m.coverId"
                      :src="
                        '/api/products/' + m.liveId + '/images/' + m.coverId
                      "
                    />
                    <strong>{{ card(m).title }}</strong>
                    <p>
                      发送时 {{ tradePrice(card(m).price, card(m).intent) }} ·
                      {{ conditions[card(m).quality] || card(m).quality }}
                    </p>
                    <small
                      >{{ intentLabel(card(m).intent) }} · {{ card(m).area }} ·
                      {{ m.available ? "可预约" : "暂不可预约" }}</small
                    >
                    <p v-if="m.currentPrice != card(m).price">
                      现价 {{ tradePrice(m.currentPrice!, card(m).intent) }}
                    </p>
                    <div class="im-link">
                      查看详情{{
                        m.available && card(m).sellerId !== me ? "与预约" : ""
                      }}
                      ›
                    </div></RouterLink
                  >
                  <OfferDialog
                    v-if="
                      m.available &&
                      m.negotiable &&
                      String(card(m).sellerId) === peer &&
                      m.currentPrice &&
                      m.tradeVersion
                    "
                    :parts="[
                      {
                        id: m.liveId,
                        title: card(m).title,
                        price: m.currentPrice,
                        tradeVersion: m.tradeVersion,
                        negotiable: true,
                      },
                    ]"
                  />
                  <RouterLink
                    v-if="m.available && card(m).sellerId !== me"
                    :to="'/exchanges/new?target=' + m.liveId"
                    @click="remember(m)"
                    >发起换物</RouterLink
                  > </template
                ><span v-else>商品当前不可见</span>
              </div>
              <small v-if="m.body && risk(m.body)"
                >谨防站外付款和陌生链接</small
              >
              <div class="im-meta">
                <RouterLink
                  v-if="m.tradeId"
                  :to="'/trades/' + m.tradeId"
                  @click="remember(m)"
                  >预约 {{ m.tradeId.slice(-6) }}</RouterLink
                >
                <RouterLink
                  v-else-if="m.liveId && !m.card"
                  :to="'/products/' + m.liveId"
                  @click="remember(m)"
                  >咨询商品</RouterLink
                >
                <time>{{ moment(m.sent).slice(-5) }}</time><span
                  v-if="m.authorId === me"
                  >{{ delivery(m.seq, person) }}</span
                >
                <button
                  v-if="person?.canSend"
                  class="im-link"
                  @click="quote = m"
                >
                  引用
                </button>
                <button
                  v-if="m.authorId === me && recent(m.sent)"
                  class="im-link"
                  @click="recall(m)"
                >
                  撤回
                </button>
                <button class="im-link" @click="toggle(m)">
                  {{
                    selected.some((x) => x.seq === m.seq) ? "已选择 ✓" : "选择"
                  }}
                </button>
              </div>
            </div>
          </div>
        </article></template
      >
      <div v-for="j in jobs" :key="j.request" class="im-proof">
        {{ j.body?.slice(0, 60) || (j.file ? "图片" : "商品卡片") }} ·
        {{
          j.error || (j.file ? "上传中 " + (j.progress || 0) + "%" : "发送中")
        }}
        <template v-if="j.error"
          ><button class="im-link" @click="submit(j)">重试</button
          ><button class="im-link" @click="drop(j)">放弃</button></template
        >
        <button v-else-if="j.file" class="im-link" @click="cancel(j.request)">
          取消上传
        </button>
      </div>
    </div>
    <div v-if="newer || history" class="im-jump">
      <button class="im-chip on" @click="latest">
        {{ newer ? "有新消息 · " : "" }}返回最新消息 ↓
      </button>
    </div>
    <div class="im-between im-context" v-if="selected.length">
      <span>已选 {{ selected.length }} / 20</span
      ><button class="im-link" @click="selected = []">取消选择</button
      ><button class="im-link" @click="report = true">举报消息</button>
    </div>
    <div class="im-compose" v-if="person?.canSend">
      <div v-if="quote" class="im-between">
        <span class="im-ellipsis">引用 · {{ summary(quote) }}</span
        ><button class="im-link" @click="quote = undefined">取消引用</button>
      </div>
      <div class="im-tools">
        <button
          class="im-link"
          @click="tools = tools === 'emoji' ? '' : 'emoji'"
        >
          ☺ 表情
        </button>
        <button
          class="im-link"
          @click="tools = tools === 'quick' ? '' : 'quick'"
        >
          快捷回复
        </button>
        <input
          hidden
          type="file"
          multiple
          accept="image/jpeg,image/png"
          ref="input"
          @change="files(input?.files)"
        />
        <button class="im-link" v-if="person.canImage" @click="input?.click()">
          ＋ 图片
        </button>
        <button
          class="im-link"
          v-else
          @click="ElMessage.info('请先等待对方回复或开启陌生人图片权限')"
        >
          图片限制
        </button>
        <button class="im-link" @click="picker = true">商品卡片</button>
        <button
          class="im-link"
          v-if="person.trades.length"
          @click="tools = tools === 'trade' ? '' : 'trade'"
        >
          关联预约
        </button>
      </div>
      <div v-if="tools" class="im-scroll im-panel">
        <template v-if="tools === 'emoji'"
          ><button
            class="im-chip"
            v-for="v in [
              '🙂',
              '😊',
              '😄',
              '😅',
              '😃',
              '😉',
              '🤝',
              '👍',
              '👌',
              '🙋',
              '🙏',
              '🤔',
              '❤️',
              '☕',
              '📦',
              '🚲',
              '✅',
              '🕒',
              '🌷',
              '🎁',
            ]"
            :key="v"
            @click="text += v"
          >
            {{ v }}
          </button></template
        >
        <template v-if="tools === 'quick'"
          ><RouterLink to="/chat?tab=settings">管理常用语</RouterLink
          ><button
            class="im-chip"
            v-for="v in [...(myPrefs?.phrases || []), ...quick]"
            :key="v"
            @click="
              text += v;
              tools = '';
            "
          >
            {{ v }}
          </button></template
        >
        <template v-if="tools === 'trade'"
          ><button
            v-for="t in person.trades"
            :key="t.id"
            class="im-chip"
            @click="
              trade = t.id;
              tools = '';
            "
          >
            {{ t.id.slice(-6) }} · {{ statuses[t.status] || t.status }}
          </button></template
        >
      </div>
      <div class="im-tools" v-if="previews.length">
        <button
          class="im-preview"
          v-for="(p, i) in previews"
          :key="p.url"
          @click="remove(i)"
          aria-label="移除图片"
        >
          <img :src="p.url" />×
        </button>
      </div>
      <div class="im-between">
        <el-input
          type="textarea"
          v-model="text"
          :autosize="{ minRows: 2, maxRows: 5 }"
          resize="none"
          placeholder="输入消息，Shift + Enter 换行"
          @keydown="keypress"
          @paste="files($event.clipboardData?.files)"
        /><el-button
          :disabled="!validText(text) && !previews.length"
          :loading="sending"
          type="primary"
          @click="send()"
          >发送</el-button
        >
      </div>
      <small
        >{{
          risk(text)
            ? "请勿透露验证码或私下转账"
            : "聊天不构成正式报价，交易请使用预约或换物流程"
        }}
        · {{ Array.from(text).length }}/2000</small
      >
    </div>
    <div class="im-empty" v-else-if="person">
      当前暂时无法私聊。已有交易请通过交易中心处理。
    </div>
    <el-dialog
      v-model="info"
      title="会话设置"
      width="min(410px,94vw)"
      append-to-body
    >
      <div v-if="person" class="im-switches">
        <label
          >置顶会话<el-switch
            :model-value="!!person.pinned"
            @change="flag('pinned')"
        /></label>
        <label
          >消息免打扰<el-switch
            :model-value="!!person.muted"
            @change="flag('muted')"
        /></label>
        <el-button @click="flag('hidden')">{{
          person.hidden ? "恢复会话" : "隐藏会话"
        }}</el-button>
        <el-button @click="toggleBlock">{{
          person.blocked ? "解除拉黑" : "拉黑对方"
        }}</el-button>
        <p>在消息下方点“选择”，可同时举报多条记录。隐藏不会删除历史记录。</p>
      </div></el-dialog
    >
    <el-dialog
      v-model="picker"
      append-to-body
      title="发送商品卡片"
      width="min(600px,96vw)"
      ><ChatPicker v-if="picker" @select="send"
    /></el-dialog>
    <el-dialog
      v-model="report"
      title="举报私聊"
      append-to-body
      width="min(480px,95vw)"
    >
      <div class="im-scroll" style="max-height: 20vh">
        <p class="im-proof" v-for="m in selected" :key="m.seq">
          {{ moment(m.sent) }} · {{ summary(m) }}
        </p>
      </div>
      <el-select v-model="category"
        ><el-option
          v-for="(v, k) in {
            SPAM: '广告营销',
            OFFSITE: '诱导站外交易',
            MISLEADING: '虚假商品信息',
            FLOOD: '恶意刷屏',
            ABUSE: '辱骂骚扰',
            FRAUD: '涉嫌欺诈',
            PRIVACY: '侵犯隐私',
            ILLEGAL: '违规内容',
            OTHER: '其他',
          }"
          :key="k"
          :label="v"
          :value="k"
      /></el-select>
      <el-input
        type="textarea"
        v-model="reason"
        placeholder="请说明举报原因"
        :rows="3"
        maxlength="390"
        show-word-limit
      />
      <el-checkbox v-model="alsoBlock">同时拉黑对方</el-checkbox>
      <el-button
        type="primary"
        :disabled="!reason.trim() || !selected.some((m) => m.authorId === peer)"
        :loading="reportBusy"
        @click="submitReport"
        >提交举报</el-button
      ></el-dialog
    >
  </section>
</template>
