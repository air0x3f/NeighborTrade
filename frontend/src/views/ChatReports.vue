<script setup lang="ts">
import { ref, onMounted } from "vue";
import { api, query } from "../core/api";
import { base, chatError, moment } from "../core/chat";
import ChatRecords from "../components/ChatRecords.vue";
import ContactLink from "../components/ContactLink.vue";
import { ElMessageBox } from "element-plus";
const props = defineProps<{ personal?: boolean }>();
type Row = {
  id: string;
  category: string;
  state: string;
  mine: number;
  peerId?: string;
  reason?: string;
  created: string;
  decision?: string;
  version: number;
  canRequestMore?: boolean;
};
const labels: Record<string, string> = {
  PENDING: "待领取",
  PROCESSING: "处理中",
  RESOLVED: "已处理",
  DISMISSED: "不予处理",
  DUPLICATE: "重复举报",
  MORE: "需要补充",
};
const categories: Record<string, string> = {
  SPAM: "广告营销",
  OFFSITE: "诱导站外交易",
  MISLEADING: "虚假商品信息",
  FLOOD: "恶意刷屏",
  ABUSE: "辱骂威胁",
  FRAUD: "疑似诈骗",
  PRIVACY: "侵犯隐私",
  ILLEGAL: "违规信息",
  OTHER: "其他",
};
const page = ref(1),
  category = ref(""),
  state = ref(""),
  list = ref<Row[]>([]),
  busy = ref(false),
  error = ref("");
const path = base + (props.personal ? "" : "/admin") + "/reports";
async function load(n = 1) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    list.value = await api<Row[]>(
      path +
        query({ category: category.value, state: state.value, page: n - 1 }),
    );
    page.value = n;
  } catch (e) {
    error.value = chatError(e);
  } finally {
    busy.value = false;
  }
}
onMounted(() => load());
async function process(r: Row, result: string) {
  let note = "";
  if (result !== "PROCESSING") {
    const dlg = await ElMessageBox.prompt(
      props.personal
        ? "请补充相关情况，最多400字"
        : "填写反馈给举报人的说明，不得披露他人私人资料",
      props.personal ? "补充材料" : labels[result]!,
      {
        inputPattern: /\S/,
        inputErrorMessage: "请填写说明",
        inputType: "textarea",
      },
    ).catch(() => null);
    if (!dlg) return;
    note = dlg.value;
  }
  if (busy.value) return;
  busy.value = true;
  try {
    await api(
      path + "/" + r.id + (props.personal ? "/note" : ""),
      props.personal ? "POST" : "PUT",
      props.personal ? { note } : { result, note, version: r.version },
    );
    busy.value = false;
    await load(page.value);
  } catch (e) {
    error.value = chatError(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section class="panel">
    <h2>{{ personal ? "我的举报" : "聊天举报管理" }}</h2>
    <div v-if="!personal" class="im-line">
      <el-select
        v-model="category"
        placeholder="全部分类"
        clearable
        @change="load()"
        ><el-option v-for="(v, k) in categories" :key="k" :value="k" :label="v"
      /></el-select>
      <el-select
        v-model="state"
        placeholder="全部状态"
        clearable
        @change="load()"
        ><el-option v-for="(v, k) in labels" :key="k" :value="k" :label="v"
      /></el-select>
    </div>
    <p class="muted">
      仅处理披露的材料。涉及处罚时按原有平台治理、复核及救济流程处理。
    </p>
    <el-alert v-if="error" :title="error" type="error" /><el-button
      @click="load(page)"
      :loading="busy"
      >刷新记录</el-button
    >
    <article class="im-proof" v-for="r in list" :key="r.id">
      <strong>{{ categories[r.category] }} · {{ labels[r.state] }}</strong>
      <p>{{ moment(r.created) }} · 编号 {{ r.id }}</p>
      <template v-if="personal"
        ><p>{{ r.reason }}</p>
        <p>{{ r.decision }}</p>
        <ContactLink :peer="r.peerId" block label="查看会话" /><el-button
          v-if="r.state === 'MORE'"
          @click="process(r, 'MORE')"
          >补充说明</el-button
        ></template
      >
      <template v-else
        ><el-button
          v-if="r.state === 'PENDING'"
          @click="process(r, 'PROCESSING')"
          >领取处理</el-button
        >
        <ChatRecords v-if="Number(r.mine)" :report="r.id" />
        <div class="im-line" v-if="Number(r.mine) && r.state === 'PROCESSING'">
          <el-button
            v-for="k in r.canRequestMore
              ? ['RESOLVED', 'DISMISSED', 'DUPLICATE', 'MORE']
              : ['RESOLVED', 'DISMISSED', 'DUPLICATE']"
            :key="k"
            @click="process(r, k)"
            >{{ labels[k] }}</el-button
          >
        </div></template
      >
    </article>
    <el-empty v-if="!busy && !list.length" description="暂无举报" />
    <div class="im-line">
      <el-button :disabled="page <= 1" @click="load(page - 1)">上一页</el-button
      >{{ page
      }}<el-button :disabled="list.length < 20" @click="load(page + 1)"
        >下一页</el-button
      >
    </div>
  </section>
</template>
