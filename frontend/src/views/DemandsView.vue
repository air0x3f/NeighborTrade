<script setup lang="ts">
import { deliveryLabel, type History } from "../core/delivery";
import { onMounted, onBeforeUnmount, ref, reactive, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessageBox, ElMessage } from "element-plus";
import { api, query, privateDocument } from "../core/api";
import { auth, hasRole } from "../core/auth";
import type { Category, Page } from "../core/models";
import { conditions, errorText } from "../core/display";
import { marketRegions } from "../core/regions";
import {
  type Demand,
  type Reply,
  type Option,
  methods,
  matches,
  area,
  budget,
} from "../core/demands";
import { terms, yuan, stamp, picture } from "../core/trading";
import OfferDialog from "../components/OfferDialog.vue";
import DemandForm from "../components/DemandForm.vue";
import SecureImage from "../components/SecureImage.vue";
const route = useRoute(),
  router = useRouter(),
  me = auth.user?.id,
  id = String(route.params.id || ""),
  base = "/api/demands";
const user = hasRole("USER"),
  staff = hasRole("ADMIN", "AUDITOR");
const tabs = [
  ["hall", "需求大厅"],
  ...(user
    ? [
        ["mine", "我的需求"],
        ["replies", "我的响应"],
      ]
    : []),
  ...(staff ? [["audit", "审核与举报"]] : []),
] as [string, string][];
const filter = reactive({
  q: "",
  tab: "hall",
  kind: "",
  quality: "",
  category: "",
  delivery: "",
  min: "",
  max: "",
  sort: "latest",
  ...route.query,
});
const place = ref<string[]>(
    [route.query.province, route.query.city].filter(Boolean) as string[],
  ),
  page = ref(Number(route.query.page || 1));
const busy = ref(false),
  error = ref(""),
  show = ref(false),
  categories = ref<Category[]>([]),
  total = ref(0),
  rows = ref<Demand[]>([]),
  item = ref<Demand>(),
  options = ref<Option[]>([]),
  product = ref(""),
  note = ref(""),
  photo = ref("");
const owner = computed(() => me === item.value?.owner_id),
  selected = computed(() => options.value.find((x) => x.id === product.value));
function flatten(items: Category[]): Category[] {
  return items.flatMap((c) => [c, ...flatten(c.children || [])]);
}
function params(p: number) {
  return {
    ...filter,
    province: place.value?.[0],
    city: place.value?.[1],
    page: p,
  };
}
function search(p = 1) {
  page.value = p;
  void router.push("/demands" + query(params(p)));
  if (route.fullPath === "/demands" + query(params(p))) void load();
}
function revoke() {
  if (photo.value) URL.revokeObjectURL(photo.value);
  photo.value = "";
}
let left = false;
onBeforeUnmount(() => {
  left = true;
  revoke();
});
const fetching = ref(false),
  historyError = ref("");
let generation = 0;
async function moreReplies() {
  const d = item.value,
    version = generation;
  if (!d?.replyCursor || fetching.value || busy.value) return;
  fetching.value = true;
  historyError.value = "";
  try {
    const result = await api<History<Reply>>(
      base + "/" + id + "/replies?size=50&before=" + d.replyCursor,
    );
    if (left || version !== generation || auth.user?.id !== me) return;
    d.replies?.push(...result.content);
    d.replyCursor = result.nextCursor;
    d.replyTotal = result.total;
  } catch (e) {
    if (version === generation) historyError.value = errorText(e);
  } finally {
    if (version === generation) fetching.value = false;
  }
}
async function load() {
  generation++;
  fetching.value = false;
  historyError.value = "";
  busy.value = true;
  error.value = "";
  try {
    if (id) {
      const d = await api<Demand>(base + "/" + id);
      if (left || auth.user?.id !== me) return;
      item.value = d;
      revoke();
      if (d.hasPhoto) {
        const blob = await privateDocument("photo", id);
        if (!left) photo.value = URL.createObjectURL(blob);
      }
      if (user && !owner.value && d.visible && d.remaining > 0)
        options.value = await api(base + "/options?demand=" + id);
    } else {
      const data = await api<Page<Demand>>(
        base + query(params(page.value - 1)),
      );
      rows.value = data.content;
      total.value = data.totalElements;
    }
  } catch (e) {
    error.value = errorText(e);
  } finally {
    busy.value = false;
  }
}
onMounted(async () => {
  try {
    categories.value = flatten(await api<Category[]>("/api/categories/tree"));
  } catch (e) {
    ElMessage.warning(errorText(e));
  }
  await load();
});
async function saved(key: string) {
  show.value = false;
  ElMessage.success("草稿已保存");
  if (key === id) await load();
  else await router.push("/demands/" + key);
}
async function act(action: string, title: string, r?: Reply) {
  if (!item.value || busy.value) return;
  busy.value = true;
  try {
    let value = note.value;
    if (["REFUSE", "REPORT", "HIDE"].includes(action))
      value = (
        await ElMessageBox.prompt("请填写原因", title, {
          inputValidator: (v) => !!v?.trim() && v.length <= 300,
        })
      ).value;
    else
      await ElMessageBox.confirm(
        action === "CONVERT"
          ? "将按商品当前条件发起正式预约或换物，仍需对方同意。"
          : title + " · " + item.value.title,
        "确认操作",
        { confirmButtonText: title, cancelButtonText: "返回" },
      );
    if (action === "CONVERT") {
      const linked = await api<{ trade_id?: string; proposal_id?: string }>(
        base + "/responses/" + r!.id + "/convert",
        "POST",
      );
      await router.push(
        linked.trade_id
          ? "/trades/" + linked.trade_id
          : "/exchanges/" + linked.proposal_id,
      );
      return;
    }
    await api(base + "/" + id, "POST", {
      revision: item.value.revision,
      action,
      reply: r?.id,
      product: action === "RESPOND" ? product.value : undefined,
      note: value,
    });
    product.value = "";
    note.value = "";
    ElMessage.success("已处理");
    await load();
  } catch (e) {
    if (e !== "cancel" && e !== "close") {
      ElMessage.warning(errorText(e));
      await load();
    }
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="deal-page">
    <div class="deal-bar">
      <h1>{{ id ? "需求详情" : "求购与求换" }}</h1>
      <div class="deal-actions">
        <RouterLink
          v-if="user"
          :to="
            item?.kind === 'SWAP' && owner
              ? '/exchanges?demand=' + id
              : item?.kind === 'SWAP'
                ? '/exchanges?peer=' + item.owner_id
                : '/exchanges'
          "
          >换物条件与匹配</RouterLink
        >
        <RouterLink v-if="id" to="/demands">需求大厅</RouterLink
        ><el-button v-if="user && !id" type="primary" @click="show = true"
          >发布需求</el-button
        ><el-button v-if="id" :loading="busy" @click="load">刷新</el-button>
      </div>
    </div>
    <el-dialog
      v-model="show"
      width="min(680px,95vw)"
      destroy-on-close
      :close-on-click-modal="false"
      :title="id ? '编辑需求' : '发布需求'"
      ><DemandForm :item="item" :categories="categories" @saved="saved"
    /></el-dialog>
    <p v-if="error" class="deal-error">
      {{ error }} <el-button link @click="load">重试</el-button>
    </p>
    <template v-if="!id">
      <div class="deal-actions">
        <RouterLink
          v-for="[key, label] in tabs"
          :key="key"
          :class="filter.tab === key ? 'deal-tag' : ''"
          :to="'/demands?tab=' + key"
          >{{ label }}</RouterLink
        >
      </div>
      <section class="deal-box">
        <div class="deal-actions">
          <el-input
            style="flex: 1; min-width: 140px"
            v-model="filter.q"
            placeholder="搜索标题、品牌或型号"
            clearable
            @keyup.enter="search()"
          /><el-select
            v-model="filter.kind"
            style="width: 110px"
            clearable
            placeholder="全部类型"
            ><el-option value="BUY" label="求购" /><el-option
              value="SWAP"
              label="求换" /></el-select
          ><el-button type="primary" @click="search()">搜索</el-button>
        </div>
        <details>
          <summary>更多条件与排序</summary>
          <div class="deal-fields">
            <el-select
              v-model="filter.category"
              placeholder="分类"
              filterable
              clearable
              ><el-option
                v-for="c in categories"
                :key="c.id"
                :value="c.id"
                :label="c.name"
            /></el-select>
            <el-cascader
              v-model="place"
              :options="marketRegions"
              :props="{ checkStrictly: true }"
              clearable
              placeholder="地区"
            />
            <el-select v-model="filter.quality" placeholder="成色" clearable
              ><el-option
                v-for="(v, k) in conditions"
                :key="k"
                :value="k"
                :label="v"
            /></el-select>
            <el-select
              v-model="filter.delivery"
              clearable
              placeholder="交接方式"
              ><el-option
                v-for="(v, k) in methods"
                :key="k"
                :value="k"
                :label="v"
            /></el-select>
            <el-input
              v-model="filter.min"
              inputmode="decimal"
              placeholder="最低预算"
            /><el-input
              v-model="filter.max"
              inputmode="decimal"
              placeholder="最高预算"
            />
            <el-select v-model="filter.sort"
              ><el-option value="latest" label="最新发布" /><el-option
                value="due"
                label="即将到期"
            /></el-select>
          </div>
          <div class="deal-actions">
            <el-button @click="search()">应用筛选</el-button
            ><RouterLink to="/demands">重置</RouterLink>
          </div>
        </details>
      </section>
      <div class="deal-grid" v-loading="busy">
        <RouterLink
          class="deal-card"
          v-for="d in rows"
          :key="d.id"
          :to="'/demands/' + d.id"
        >
          <div class="deal-bar">
            <span class="deal-tag"
              >{{ d.kind === "BUY" ? "求购" : "求换" }} ·
              {{ d.categoryName }}</span
            ><small>{{ terms[d.state] }}</small>
          </div>
          <h3>{{ d.title }}</h3>
          <strong>{{ budget(d) }}</strong>
          <p class="deal-caption">
            {{ area(d) }} · {{ methods[d.delivery] }} · 需要 {{ d.quantity }} 件
          </p>
          <div class="deal-bar">
            <small>{{ d.ownerName }}</small><small
              >{{ stamp(d.expires) }} 到期</small
            >
          </div>
        </RouterLink>
      </div>
      <el-empty
        v-if="!busy && !error && !rows.length"
        description="当前没有符合条件的需求"
      />
      <el-pagination
        v-if="total > 20"
        :current-page="page"
        layout="prev,pager,next"
        :page-size="20"
        :total="total"
        @current-change="search"
      />
    </template>
    <template v-else-if="item">
      <section class="deal-box">
        <div class="deal-bar">
          <span class="deal-tag"
            >{{ item.kind === "BUY" ? "求购" : "求换" }} ·
            {{ terms[item.state] }}</span
          ><small>第 {{ item.revision }} 版 · {{ item.ownerName }}</small>
        </div>
        <h2>{{ item.title }}</h2>
        <div class="deal-band">
          <strong>{{ budget(item) }}</strong>
          <p>
            需要 {{ item.quantity }} 件 · 已完成 {{ item.completed }} · 处理中
            {{ item.processing }} · 剩余 {{ item.remaining }}
          </p>
          <RouterLink
            v-if="item.offered_id"
            :to="'/products/' + item.offered_id"
            ><SecureImage
              v-if="item.coverId"
              class="deal-photo"
              :src="picture(item.offered_id, item.coverId)!"
            />
            查看交换商品 ›</RouterLink
          >
        </div>
        <p>
          {{ item.categoryName }} · {{ item.brand }} {{ item.model_name }} ·
          {{ conditions[item.quality] || "不限成色" }}
        </p>
        <p class="deal-note">{{ item.details }}</p>
        <img
          v-if="photo"
          style="max-width: 100%; max-height: 320px"
          alt="参考图"
          :src="photo"
        />
        <p class="deal-caption">
          {{ area(item) }} · {{ methods[item.delivery] }} ·
          {{ stamp(item.expires) }} 到期
        </p>
        <p v-if="item.reason">处理说明 · {{ item.reason }}</p>
        <div v-if="owner" class="deal-actions">
          <el-button
            v-if="
              ['DRAFT', 'PAUSED', 'REJECTED', 'EXPIRED'].includes(item.state) &&
              !item.processing &&
              !item.completed
            "
            @click="show = true"
            >编辑需求</el-button
          >
          <el-button
            v-if="['DRAFT', 'PAUSED', 'REJECTED'].includes(item.state)"
            type="primary"
            @click="act('SUBMIT', '提交审核')"
            >提交审核</el-button
          >
          <template v-if="item.visible"
            ><el-button @click="act('PAUSE', '暂停展示')">暂停展示</el-button
            ><el-button
              v-if="!item.processing"
              @click="act('FULFILL', '标记已满足')"
              >标记已满足</el-button
            ></template
          >
          <el-button
            v-if="!['FULFILLED', 'CLOSED'].includes(item.state)"
            @click="act('CLOSE', '关闭需求')"
            >关闭需求</el-button
          >
        </div>
        <template v-else-if="staff">
          <p v-for="r in item.reports" :key="r.happened">举报 · {{ r.note }}</p>
          <div class="deal-actions" v-if="item.state === 'PENDING_REVIEW'">
            <el-button type="primary" @click="act('APPROVE', '审核通过')"
              >审核通过</el-button
            ><el-button @click="act('REFUSE', '退回修改')">退回修改</el-button>
          </div>
          <div class="deal-actions" v-else-if="item.visible">
            <el-button @click="act('HIDE', '暂停违规需求')"
              >暂停违规需求</el-button
            ><el-button
              v-if="item.reports?.length"
              @click="act('DISMISS', '驳回举报')"
              >驳回举报</el-button
            >
          </div></template
        >
        <template v-else-if="user && item.visible"
          ><div class="deal-actions">
            <RouterLink :to="'/chat?peer=' + item.owner_id"
              >联系发布者</RouterLink
            ><el-button link @click="act('REPORT', '举报需求')"
              >举报需求</el-button
            >
          </div>
          <template v-if="item.remaining > 0"
            ><h3>选择我的商品响应</h3>
            <p class="deal-caption">
              匹配提示仅供参考，交接方式请与发布者确认。响应不会占用商品。
            </p>
            <el-select
              v-model="product"
              filterable
              placeholder="选择可用商品"
              no-data-text="暂无符合类型的可用商品"
              ><el-option
                v-for="p in options"
                :key="p.id"
                :value="p.id"
                :label="p.title + ' · ' + yuan(p.price)"
            /></el-select>
            <p v-if="selected" class="deal-caption">{{ matches(selected) }}</p>
            <el-input
              v-model="note"
              placeholder="补充说明（选填）"
              maxlength="300"
            />
            <el-button
              type="primary"
              :disabled="!product || busy"
              @click="act('RESPOND', '提交响应')"
              >提交响应</el-button
            ></template
          ></template
        >
        <RouterLink v-else-if="!me" to="/login">登录后参与响应</RouterLink>
      </section>
      <h2 v-if="item.replies?.length">
        {{ owner ? "收到的响应" : "我的响应" }} · {{ item.replyTotal }}
      </h2>
      <article class="deal-card" v-for="r in item.replies" :key="r.id">
        <div class="deal-bar">
          <RouterLink :to="'/products/' + r.product_id"
            >{{ r.title }} · {{ yuan(r.price) }} ›</RouterLink
          ><span class="deal-tag">{{
            terms[r.tradeStatus || r.exchangeStatus || r.state] || "处理中"
          }}</span>
        </div>
        <p>{{ deliveryLabel(r.delivery_mode) }} · {{ r.note }}</p>
        <div class="deal-actions">
          <RouterLink
            :to="'/chat?peer=' + (owner ? r.responder : item.owner_id)"
            >联系对方</RouterLink
          >
          <RouterLink v-if="r.linkedTrade" :to="'/trades/' + r.linkedTrade"
            >查看交易</RouterLink
          ><RouterLink v-if="r.proposal_id" :to="'/exchanges/' + r.proposal_id"
            >查看换物</RouterLink
          >
          <template v-if="r.state === 'SENT'"
            ><template v-if="owner">
              <template v-if="item.visible && item.remaining && r.validItem">
                <OfferDialog
                  v-if="item.kind === 'BUY' && r.negotiable"
                  :parts="[
                    {
                      id: r.product_id,
                      price: r.price,
                      title: r.title,
                      negotiable: true,
                      tradeVersion: r.trade_version,
                    },
                  ]"
                  :reply="r.id"
                />
                <el-button
                  type="primary"
                  @click="
                    act(
                      'CONVERT',
                      item.kind === 'BUY' ? '原价预约' : '发起换物',
                      r,
                    )
                  "
                  >{{
                    item.kind === "BUY" ? "原价预约" : "发起换物"
                  }}</el-button
                > </template
              ><span v-else>当前响应不可转交易</span
              ><el-button @click="act('DECLINE', '婉拒', r)"
                >婉拒</el-button
              ></template
            >
            <el-button v-else @click="act('WITHDRAW', '撤回响应', r)"
              >撤回响应</el-button
            ></template
          >
        </div>
      </article>
      <p v-if="historyError" role="alert">{{ historyError }}</p>
      <el-button
        v-if="item.replyCursor"
        :loading="fetching"
        @click="moreReplies"
        >加载更早响应</el-button
      > </template
    ><el-skeleton v-else-if="busy" animated />
  </div>
</template>
