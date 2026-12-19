<script setup lang="ts">
import { ref, computed, nextTick, onBeforeUnmount, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { api, asId, query } from "../core/api";
import {
  base,
  chatError,
  drafts,
  pending,
  moment,
  type Thread,
  type Msg,
  messageLabel,
} from "../core/chat";
import { auth } from "../core/auth";
import { people } from "../core/identities";
import ChatNav from "../components/ChatNav.vue";
import ChatSettings from "../components/ChatSettings.vue";
import ChatReports from "./ChatReports.vue";
import ChatRoom from "../components/ChatRoom.vue";
import SecureImage from "../components/SecureImage.vue";
import PersonLink from "../components/PersonLink.vue";
const route = useRoute(),
  router = useRouter();
const peer = computed(() =>
  /^\d+$/.test(String(route.query.peer || "")) ? asId(route.query.peer) : "",
);
const list = ref<HTMLElement>();
const saved = window.history.state?.inbox;
let restore = !!saved;
function remember() {
  window.history.replaceState(
    {
      ...window.history.state,
      inbox: {
        top: list.value?.scrollTop,
        page: page.value,
        q: q.value,
        filter: filter.value,
      },
    },
    "",
  );
}
const page = ref(saved?.page || 0),
  q = ref(saved?.q || ""),
  filter = ref(saved?.filter || ""),
  inbox = ref<Thread[]>([]),
  error = ref(""),
  busy = ref(false);
let stamp = 0,
  timer = 0;
async function load(reset = false) {
  if (route.query.tab) return;
  if (reset) page.value = 0;
  const turn = ++stamp;
  busy.value = true;
  try {
    const result = await api<Thread[]>(
      base +
        "/inbox" +
        query({
          q: q.value,
          unread: filter.value === "unread",
          hidden: filter.value === "hidden",
          page: page.value,
        }),
    );
    if (stamp !== turn) return;
    inbox.value = result;
    error.value = "";
    if (restore) {
      restore = false;
      await nextTick();
      if (list.value) list.value.scrollTop = saved.top || 0;
    }
  } catch (e) {
    if (stamp === turn) error.value = chatError(e);
  } finally {
    if (stamp === turn) busy.value = false;
  }
}
function trigger() {
  clearTimeout(timer);
  timer = window.setTimeout(() => load(true), 300);
}
function sync() {
  void load();
}
async function all() {
  try {
    await api(base + "/read-all", "POST");
    await load();
    window.dispatchEvent(new Event("nt-chat"));
    window.dispatchEvent(new Event("nt-notice-read"));
  } catch (e) {
    error.value = chatError(e);
  }
}
const searchOpen = ref(false),
  term = ref(""),
  category = ref(""),
  from = ref(""),
  to = ref(""),
  only = ref(!!peer.value),
  results = ref<Msg[]>([]),
  index = ref(0),
  ran = ref(false),
  finding = ref(false);
async function search(n = 0) {
  if (finding.value) return;
  finding.value = true;
  try {
    results.value = await api<Msg[]>(
      base +
        "/search" +
        query({
          q: term.value,
          kind: category.value,
          from: from.value,
          to: to.value,
          peer: only.value ? peer.value : "",
          page: n,
        }),
    );
    index.value = n;
    ran.value = true;
  } catch (e) {
    ElMessage.warning(chatError(e));
  } finally {
    finding.value = false;
  }
}
function parts(m: Msg) {
  const t = messageLabel(m.kind, m.body) || "";
  return term.value ? t.split(term.value) : [t];
}
function choose(m: Msg) {
  searchOpen.value = false;
  void router.push({ path: "/chat", query: { peer: m.peerId, at: m.seq } });
}
function refresh() {
  sync();
  if (searchOpen.value && ran.value) void search(index.value);
}
onMounted(() => {
  sync();
  window.addEventListener("nt-chat", refresh);
});
onBeforeUnmount(() => {
  stamp++;
  clearTimeout(timer);
  window.removeEventListener("nt-chat", refresh);
});
</script>
<template>
  <ChatNav />
  <ChatSettings v-if="route.query.tab === 'settings'" />
  <ChatReports v-else-if="route.query.tab === 'reports'" personal />
  <div v-else class="im-shell" :class="{ 'has-peer': peer }">
    <aside class="im-side">
      <div class="im-sidebar-tools">
        <div class="im-between">
          <strong>我的会话</strong
          ><button class="im-link" @click="all">全部私聊已读</button>
        </div>
        <el-input
          v-model="q"
          placeholder="搜索联系人昵称"
          clearable
          @input="trigger"
          @keyup.enter="load(true)"
        />
        <div class="im-between">
          <div>
            <button
              v-for="(v, k) in { '': '全部', unread: '未读', hidden: '隐藏' }"
              :key="k"
              class="im-chip"
              :class="{ on: filter === k }"
              @click="
                filter = k;
                load(true);
              "
            >
              {{ v }}
            </button>
          </div>
          <button
            class="im-link"
            @click="
              only = false;
              searchOpen = true;
            "
          >
            查记录
          </button>
        </div>
      </div>
      <el-alert v-if="error" type="warning" :title="error" /><el-button
        v-if="error"
        @click="sync"
        >重试</el-button
      >
      <div ref="list" class="im-scroll">
        <RouterLink
          @click.capture="remember"
          v-for="r in inbox"
          :key="r.id"
          :to="{ path: '/chat', query: { peer: r.peerId } }"
          class="im-entry"
          :class="{ active: r.peerId === peer }"
        >
          <PersonLink :id="r.peerId" only /><SecureImage
            v-if="r.coverId && r.productId"
            class="im-mini"
            :src="'/api/products/' + r.productId + '/images/' + r.coverId"
          />
          <div class="im-expand">
            <div class="im-between">
              <strong>{{ r.name }}</strong><small>{{ moment(r.bumped) }}</small>
            </div>
            <div class="im-between">
              <span class="im-ellipsis">{{
                pending[auth.user!.id + ":" + r.peerId]?.some((j) => j.error)
                  ? "［发送失败］"
                  : drafts[auth.user!.id + ":" + r.peerId]
                    ? "［草稿］"
                    : r.summary
              }}</span><b v-if="r.unread">{{ r.unread }}</b>
            </div>
            <small
              >{{ r.pinned ? "置顶 · " : "" }}{{ r.muted ? "免打扰 · " : ""
              }}{{ people[r.peerId]?.badges?.slice(0, 2).join(" · ") }}</small
            >
          </div></RouterLink
        >
        <div v-if="!busy && !inbox.length" class="im-empty">
          <strong>{{ q || filter ? "暂无匹配会话" : "还没有私聊" }}</strong>
          <p>在闲置详情页联系卖家，第一条消息发出后会话会显示在这里。</p>
          <RouterLink to="/">浏览闲置</RouterLink>
        </div>
      </div>
      <div v-if="page || inbox.length === 40" class="im-line">
        <el-button
          :disabled="!page"
          @click="
            page--;
            sync();
          "
          >上一页</el-button
        ><el-button
          :disabled="inbox.length < 40"
          @click="
            page++;
            sync();
          "
          >下一页</el-button
        >
      </div>
    </aside>
    <ChatRoom
      v-if="peer"
      :peer="peer"
      @search="
        only = true;
        searchOpen = true;
      "
    />
    <div v-else class="im-empty im-welcome">
      <svg
        width="108"
        height="88"
        viewBox="0 0 108 88"
        fill="none"
        aria-hidden="true"
      >
        <path
          d="M36 24h48q14 0 14 14v19q0 12-12 12h-4l-1 13-17-13H36z"
          fill="#bedad0"
        />
        <path
          d="M20 6h42q14 0 14 14v22q0 13-13 13H39L21 69V55Q6 55 6 41V20Q6 6 20 6Z"
          fill="#176850"
        />
        <path
          d="M22 24h38M22 36h22"
          stroke="white"
          stroke-width="4"
          stroke-linecap="round"
        />
      </svg>
      <h2>选择一个会话</h2>
      <p>可以先咨询物品细节，再决定是否预约或换物。</p>
      <span>交易和平台提醒保留在“全部通知”中。</span>
    </div>
    <el-dialog
      v-model="searchOpen"
      title="搜索聊天记录"
      width="min(620px,95vw)"
      append-to-body
    >
      <div class="im-line">
        <el-input
          v-model="term"
          clearable
          placeholder="消息内容或商品标题"
          @keyup.enter="search()"
        /><el-select v-model="category" clearable placeholder="全部类型"
          ><el-option
            v-for="(v, k) in {
              TEXT: '文字',
              IMAGE: '图片',
              PRODUCT: '商品',
              SYSTEM: '交易事件',
            }"
            :key="k"
            :label="v"
            :value="k"
        /></el-select>
      </div>
      <div class="im-line">
        <input v-model="from" type="date" aria-label="起始日期" />至<input
          type="date"
          v-model="to"
          aria-label="结束日期"
        /><el-checkbox v-if="peer" v-model="only">当前会话</el-checkbox
        ><el-button type="primary" :loading="finding" @click="search()"
          >搜索</el-button
        >
      </div>
      <div class="im-scroll" style="max-height: 45vh">
        <button
          v-for="m in results"
          :key="m.id"
          class="im-result"
          @click="choose(m)"
        >
          <small>{{ moment(m.sent) }} · 定位消息</small>
          <div>
            <template v-for="(part, i) in parts(m)" :key="i"
              ><mark v-if="i">{{ term }}</mark
              >{{ part }}</template
            >
          </div>
        </button>
      </div>
      <p v-if="ran && !results.length">没有找到相关记录</p>
      <div class="im-line">
        <el-button :disabled="!index" @click="search(index - 1)"
          >上一页</el-button
        ><el-button :disabled="results.length < 30" @click="search(index + 1)"
          >下一页</el-button
        >
      </div></el-dialog
    >
  </div>
</template>
