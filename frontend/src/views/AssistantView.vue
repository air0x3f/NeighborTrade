<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from "vue";
import { api, ApiError } from "../core/api";
import { errorText } from "../core/display";

type Mode = "DISABLED" | "LOCAL" | "REMOTE";
type Turn = { question: string; answer: string; truncated: boolean };
const examples = [
  "怎么发布物品并让别人看到？",
  "怎么用我的物品交换？",
  "轮到我候补后多久要确认？",
  "线下交接怎么签到，没见到对方怎么办？",
  "对方一直不处理取消申请怎么办？",
  "我想提交争议证据，应该去哪？",
];
const mode = ref<Mode>();
const loading = ref(false);
const statusError = ref("");
const chatError = ref("");
const draft = ref("");
const turns = ref<Turn[]>([]);
const pending = ref("");
const conversation = ref<HTMLElement>();
const available = computed(
  () => mode.value === "LOCAL" || mode.value === "REMOTE",
);
const canSend = computed(
  () => available.value && !pending.value && !!draft.value.trim(),
);

async function loadStatus() {
  loading.value = true;
  statusError.value = "";
  try {
    mode.value = await api<Mode>("/api/assistant/status");
  } catch (error) {
    statusError.value = errorText(error);
  } finally {
    loading.value = false;
  }
}

async function showLatest() {
  await nextTick();
  const list = conversation.value;
  if (list) list.scrollTop = list.scrollHeight;
}

async function send() {
  if (!canSend.value) return;
  const question = draft.value.trim();
  chatError.value = "";
  pending.value = question;
  void showLatest();
  const history = turns.value
    .slice(-4)
    .map(({ question, answer }) => ({ question, answer }));
  try {
    const reply = await api<Pick<Turn, "answer" | "truncated">>(
      "/api/assistant/chat",
      "POST",
      {
        message: question,
        history,
      },
    );
    turns.value.push({ question, ...reply });
    draft.value = "";
  } catch (error) {
    if (error instanceof ApiError && error.code === "TIMEOUT") {
      chatError.value = "模型回复超时，问题已保留，可稍后重试。";
    } else {
      chatError.value = errorText(error);
    }
  } finally {
    pending.value = "";
    void showLatest();
  }
}

function clearChat() {
  turns.value = [];
  draft.value = "";
  chatError.value = "";
}

onMounted(loadStatus);
</script>

<template>
  <div class="page-heading assistant-heading">
    <h1>AI 助手</h1>
    <p>询问商品发布、预约、换物与平台处理的操作步骤。</p>
  </div>
  <section class="panel assistant-panel" aria-label="问答对话">
    <header class="assistant-toolbar">
      <div class="assistant-identity">
        <span class="assistant-icon" aria-hidden="true">✦</span>
        <div>
          <h2>邻里易物问答</h2>
          <p class="muted" role="status">
            {{
              loading
                ? "正在检查模型"
                : mode === "REMOTE"
                  ? "云端模型"
                  : mode === "LOCAL"
                    ? "本机模型"
                    : "模型未启用"
            }}
          </p>
        </div>
      </div>
      <el-button
        :disabled="!!pending || (!turns.length && !draft)"
        @click="clearChat"
        >清空对话</el-button
      >
    </header>

    <div v-if="statusError" class="assistant-state">
      <el-alert :title="statusError" type="error" :closable="false" />
      <el-button :loading="loading" @click="loadStatus">重新检查</el-button>
    </div>
    <el-alert
      v-else-if="mode === 'DISABLED'"
      title="模型尚未配置。启用后即可提问。"
      type="info"
      :closable="false"
    />

    <div
      ref="conversation"
      class="assistant-history"
      role="log"
      aria-live="polite"
      aria-relevant="additions"
    >
      <div v-if="!turns.length && !pending" class="assistant-starters">
        <h3>可以试试这些问题</h3>
        <div class="assistant-examples">
          <button
            v-for="example in examples"
            :key="example"
            type="button"
            :disabled="!available"
            @click="draft = example"
          >
            {{ example }}
          </button>
        </div>
      </div>
      <template v-for="(turn, index) in turns" :key="index">
        <div class="assistant-message question">
          <span>你</span>
          <p>{{ turn.question }}</p>
        </div>
        <div class="assistant-message answer">
          <span>AI 助手</span>
          <p>{{ turn.answer }}</p>
          <small v-if="turn.truncated" class="muted"
            >回复达到长度上限，可以继续追问。</small
          >
        </div>
      </template>
      <template v-if="pending">
        <div class="assistant-message question">
          <span>你</span>
          <p>{{ pending }}</p>
        </div>
        <div class="assistant-message answer">
          <span>AI 助手</span>
          <p>正在生成回复…</p>
        </div>
      </template>
    </div>

    <form class="assistant-composer" @submit.prevent="send">
      <el-alert
        v-if="chatError"
        :title="chatError"
        type="error"
        :closable="false"
      />
      <label for="assistant-question">你的问题</label>
      <el-input
        id="assistant-question"
        v-model="draft"
        type="textarea"
        :rows="3"
        maxlength="500"
        show-word-limit
        :disabled="!available || !!pending"
        placeholder="例如：预约发出后，卖家有多久可以回复？"
      />
      <div class="assistant-actions">
        <p v-if="mode === 'REMOTE'" class="muted">
          问题和最近 4 轮对话会发往模型服务。请勿输入密码、私人地址或证据内容。
        </p>
        <p v-else class="muted">请勿输入密码、私人地址或证据内容。</p>
        <el-button
          native-type="submit"
          type="primary"
          :disabled="!canSend"
          :loading="!!pending"
          >发送问题</el-button
        >
      </div>
    </form>
  </section>
</template>

<style scoped>
.assistant-panel {
  display: grid;
  gap: 1rem;
  max-width: 54rem;
}
.assistant-toolbar,
.assistant-identity,
.assistant-actions {
  display: flex;
  align-items: center;
  gap: 0.8rem;
}
.assistant-toolbar,
.assistant-actions {
  justify-content: space-between;
}
.assistant-identity h2 {
  margin: 0;
  font-size: 1.12rem;
}
.assistant-identity p,
.assistant-actions p {
  margin: 0;
  font-size: 0.83rem;
}
.assistant-icon {
  display: grid;
  place-items: center;
  inline-size: 2.5rem;
  block-size: 2.5rem;
  border-radius: 0.7rem;
  background: #e8f2e7;
  color: #24583b;
  font-size: 1.2rem;
}
.assistant-state {
  display: flex;
  gap: 0.75rem;
  align-items: center;
}
.assistant-history {
  display: flex;
  flex-direction: column;
  gap: 0.9rem;
  min-height: 13rem;
  max-height: min(58vh, 36rem);
  overflow-y: auto;
  padding: 1rem;
  background: #f6f8f4;
  border-radius: 0.85rem;
}
.assistant-starters {
  align-self: center;
  margin: auto 0;
  width: min(100%, 36rem);
}
.assistant-starters h3 {
  font-size: 1rem;
  margin: 0 0 0.75rem;
}
.assistant-examples {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.6rem;
}
.assistant-examples button {
  font: inherit;
  font-size: 0.88rem;
  text-align: left;
  border: 1px solid #d9e5d6;
  border-radius: 0.55rem;
  background: white;
  color: #244b35;
  padding: 0.6rem 0.75rem;
  cursor: pointer;
}
.assistant-examples button:not(:disabled):hover {
  border-color: #487252;
}
.assistant-examples button:disabled {
  opacity: 0.55;
  cursor: default;
}
.assistant-message {
  max-width: min(92%, 39rem);
  padding: 0.65rem 0.85rem;
  border-radius: 0.7rem;
  overflow-wrap: anywhere;
}
.assistant-message span {
  font-weight: 600;
  font-size: 0.8rem;
}
.assistant-message p {
  margin: 0.2rem 0 0;
  white-space: pre-wrap;
  line-height: 1.65;
}
.assistant-message.question {
  align-self: flex-end;
  background: #e3eee2;
}
.assistant-message.answer {
  align-self: flex-start;
  background: white;
}
.assistant-composer {
  display: grid;
  gap: 0.5rem;
}
.assistant-composer label {
  font-weight: 600;
}
@media (max-width: 560px) {
  .assistant-examples {
    grid-template-columns: 1fr;
  }
  .assistant-actions {
    align-items: flex-start;
    flex-direction: column;
  }
  .assistant-actions .el-button {
    align-self: flex-end;
  }
}
</style>
