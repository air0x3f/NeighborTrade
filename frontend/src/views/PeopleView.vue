<script setup lang="ts">
import ReportEntry from "../components/ReportEntry.vue";
import ContactLink from "../components/ContactLink.vue";

import { ref, onMounted, onBeforeUnmount } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, asId, query } from "../core/api";
import {
  dims,
  tags,
  intents,
  type Profile,
  type Published,
  type Scores,
} from "../core/community";
import { updateIdentity } from "../core/identities";
import { errorText, date } from "../core/display";
import { auth } from "../core/auth";
import type { RatingSummary, Page } from "../core/models";
import SocialProducts from "../components/SocialProducts.vue";
import FollowButton from "../components/FollowButton.vue";
import PersonLink from "../components/PersonLink.vue";
import ProfileShare from "../components/ProfileShare.vue";
import ReviewCard from "../components/ReviewCard.vue";
import MembersPanel from "../components/MembersPanel.vue";
interface Report {
  trades: {
    completed: number;
    sold: number;
    bought: number;
    exchanges: number;
    gifts: number;
  };
  summary: RatingSummary;
  positiveRate?: number;
  ratings: Scores & { sellerRate?: number; published: number };
  badges: string[];
  top: { code: string; count: number }[];
}
const route = useRoute(),
  router = useRouter(),
  id = String(route.params.id),
  tab = String(route.query.tab || "items"),
  profile = ref<Profile>(),
  credit = ref<Report>(),
  error = ref(""),
  reviews = ref<Page<Published>>(),
  filter = ref("ALL"),
  page = ref(1);
const labels = {
  ALL: "全部评价",
  GOOD: "好评",
  OK: "中评",
  BAD: "差评",
  TEXT: "有文字",
  ADDED: "有追加",
  SELLER: "作为卖家",
  BUYER: "作为买家",
  EXCHANGE: "换物",
};
let seq = 0;
async function load() {
  const k = ++seq;
  error.value = "";
  try {
    const base = "/api/people/" + asId(id);
    const [user, report, list] = await Promise.all([
      api<Profile>(base),
      api<Report>(base + "/credit"),
      tab === "reviews"
        ? api<Page<Published>>(
            base +
              "/reviews" +
              query({ filter: filter.value, page: page.value - 1 }),
          )
        : undefined,
    ]);
    if (k !== seq) return;
    updateIdentity(user.user);
    profile.value = user;
    credit.value = report;
    reviews.value = list;
  } catch (e) {
    if (k === seq) {
      error.value = errorText(e);
      profile.value = undefined;
    }
  }
}
function switchTab(key: string | number) {
  router.replace({ path: route.path, query: { tab: String(key) } });
}
onMounted(() => {
  load();
  window.addEventListener("nt-community", load);
  window.addEventListener("focus", load);
});
onBeforeUnmount(() => {
  seq++;
  window.removeEventListener("nt-community", load);
  window.removeEventListener("focus", load);
});
</script>
<template>
  <div v-if="error">
    {{ error }} <el-button @click="load">重新加载</el-button>
  </div>
  <el-skeleton v-else-if="!profile || !credit" animated :rows="6" />
  <div v-else class="nt-stack">
    <section class="panel nt-hero nt-stack">
      <div class="nt-line">
        <ReportEntry
          v-if="auth.user?.id !== id"
          kind="USER"
          :target="id"
          :key="id"
        /><PersonLink
          :id="id"
          only
          large
          :fallback="profile.user.displayName"
        />
        <div class="nt-grow">
          <small
            >{{ date(profile.joinedAt).slice(0, 10) }} 加入
            {{ profile.city ? " · " + profile.city : "" }}</small
          >
          <h1>{{ profile.user.displayName }}</h1>
          {{ profile.user.signature }}
        </div>
        <div class="nt-line">
          <ContactLink :peer="id" block label="私聊" /><FollowButton
            :id="id"
          /><ProfileShare :id="id" />
        </div>
      </div>
      <p v-if="profile.bio" class="prose">{{ profile.bio }}</p>
      <div class="nt-line">
        <el-tag v-for="b in credit.badges" :key="b">{{ b }}</el-tag>
        <el-tag v-for="i in profile.interests" :key="i" effect="plain">{{
          i
        }}</el-tag>
        <span v-if="profile.followingCount != null"
          >关注 {{ profile.followingCount }}</span
        ><span v-if="profile.fanCount != null"
          >粉丝 {{ profile.fanCount }}</span
        >
        <RouterLink v-if="auth.user?.id === id" to="/account"
          >编辑我的资料</RouterLink
        >
      </div>
      <div class="nt-stats">
        <span
          v-for="(v, k) in {
            在售: profile.user.listed,
            成交: credit.trades.completed,
            出售: credit.trades.sold,
            购买: credit.trades.bought,
            换物: credit.trades.exchanges,
            赠送: credit.trades.gifts,
          }"
          :key="k"
          ><b>{{ v }}</b
          >{{ k }}</span
        >
      </div>
      <div class="nt-line">
        <strong>{{
          credit.summary.totalCount
            ? credit.summary.averageRating +
              " 分 · " +
              credit.summary.totalCount +
              " 条评分"
            : "暂无足够评价"
        }}</strong>
        <span v-if="credit.positiveRate != null"
          >综合好评率 {{ credit.positiveRate }}%</span
        >
        <span v-if="credit.ratings.sellerRate != null"
          >卖家好评率 {{ credit.ratings.sellerRate }}%</span
        >
      </div>
      <details>
        <summary>查看信用标签与统计规则</summary>
        <p>
          初次成交需 1 笔，交易达人需 20 笔，换物达人需 5 笔换物，公益赠送者需 3
          笔赠送。好评卖家至少有 10 条卖家评分且好评率达到 95%。4、5 星计好评。
        </p>
        <p>
          换物和组合按主交易计一次。大厅统计售出商品记录。已解锁及历史有效评分计入综合表现，正文仅展示获得公开授权且未隐藏的内容。标签仅描述交易历史。
        </p>
      </details>
    </section>
    <el-tabs :model-value="tab" @tab-change="switchTab"
      ><el-tab-pane label="在售闲置" name="items" /><el-tab-pane
        label="收到的评价"
        name="reviews" /><el-tab-pane
        v-if="profile.showFollowing"
        label="关注"
        name="following" /><el-tab-pane
        v-if="profile.showFans"
        label="粉丝"
        name="fans"
    /></el-tabs>
    <template v-if="tab === 'reviews'">
      <div class="panel nt-stack">
        <h2>交易表现</h2>
        <div class="nt-grid">
          <div>
            <div
              class="rating-distribution"
              v-for="(v, i) in [
                credit.summary.fiveStarCount,
                credit.summary.fourStarCount,
                credit.summary.threeStarCount,
                credit.summary.twoStarCount,
                credit.summary.oneStarCount,
              ]"
              :key="i"
            >
              <span>{{ 5 - i }} 星</span
              ><progress :value="v" :max="credit.summary.totalCount || 1" />{{
                v
              }}
            </div>
          </div>
          <div>
            <p v-for="(l, k) in dims" :key="k">
              {{ l }} · {{ credit.ratings[k] ?? "暂无评分" }}
            </p>
          </div>
        </div>
        <div class="nt-line">
          <el-tag v-for="tag in credit.top" :key="tag.code"
            >{{ tags[tag.code] }} × {{ tag.count }}</el-tag
          >
        </div>
        <h3>公开评价 · {{ credit.ratings.published }}</h3>
        <el-select
          v-model="filter"
          aria-label="评价筛选"
          @change="
            page = 1;
            load();
          "
          ><el-option v-for="(l, k) in labels" :key="k" :value="k" :label="l"
        /></el-select>
        <article
          v-for="(item, i) in reviews?.content"
          :key="i"
          class="nt-member"
        >
          <PersonLink v-if="item.authorId" :id="item.authorId" /><span v-else
            >匿名用户</span
          >
          · {{ intents[item.tradeType] }} · 作为{{
            item.role === "SELLER" ? "卖家" : "买家"
          }}收到 <ReviewCard :detail="item.detail" />
        </article>
        <el-empty v-if="!reviews?.content.length" description="暂无公开评价" />
        <el-pagination
          v-if="reviews && reviews.totalPages > 1"
          :total="reviews.totalElements"
          :page-size="12"
          layout="prev,pager,next"
          v-model:current-page="page"
          @current-change="load"
        />
      </div>
    </template>
    <MembersPanel
      v-else-if="
        (tab === 'fans' && profile.showFans) ||
        (tab === 'following' && profile.showFollowing)
      "
      :owner="id"
      :fans="tab === 'fans'"
    />
    <SocialProducts v-else :owner="id" />
  </div>
</template>
