<script setup lang="ts">
import ContactLink from "../components/ContactLink.vue";

import { ref, computed, onMounted } from "vue";
import { useRoute } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { api, query } from "../core/api";
import { conditions, date, tradePrice, errorText } from "../core/display";
import {
  available,
  groupDate,
  removeItems,
  setAlert,
  statuses,
  type SavedItem,
} from "../core/engagement";
import type { Page } from "../core/models";
import SecureImage from "../components/SecureImage.vue";
import FavoriteButton from "../components/FavoriteButton.vue";
const favorite = useRoute().path === "/favorites",
  kind = favorite ? "favorites" : "footprints",
  base = "/api/my/" + kind;
const items = ref<SavedItem[]>([]),
  picked = ref<string[]>([]),
  loading = ref(false),
  busy = ref(false),
  error = ref(""),
  record = ref(true);
const page = ref(1),
  total = ref(0),
  keyword = ref(""),
  status = ref(""),
  intentType = ref("");
const all = computed(
  () =>
    items.value.length > 0 &&
    items.value.every((i) => picked.value.includes(i.productId)),
);
function selectAll() {
  picked.value = all.value ? [] : items.value.map((i) => i.productId);
}
async function load(next = page.value) {
  if (loading.value) return;
  loading.value = true;
  error.value = "";
  picked.value = [];
  try {
    if (!favorite) record.value = await api<boolean>(base + "/privacy");
    for (;;) {
      const data = await api<Page<SavedItem>>(
        base +
          query({
            page: next - 1,
            size: 12,
            keyword: keyword.value.trim(),
            status: status.value,
            intentType: intentType.value,
          }),
      );
      if (!data.content.length && next > 1) {
        next = Math.max(1, data.totalPages);
        continue;
      }
      page.value = next;
      total.value = data.totalElements;
      items.value = data.content;
      break;
    }
  } catch (e) {
    error.value = errorText(e);
    items.value = [];
  } finally {
    loading.value = false;
  }
}
async function act(work: () => Promise<unknown>, confirm?: string) {
  if (loading.value || busy.value) return;
  busy.value = true;
  try {
    if (confirm)
      await ElMessageBox.confirm(confirm, "确认操作", {
        confirmButtonText: "确认",
        cancelButtonText: "取消",
        type: "warning",
      });
    await work();
    ElMessage.success("已更新");
    await load();
  } catch (e) {
    if (e !== "cancel" && e !== "close") ElMessage.error(errorText(e));
  } finally {
    busy.value = false;
  }
}
function batch() {
  const selected = [...picked.value];
  void act(
    () => removeItems(kind, selected),
    favorite
      ? "取消选中的 " + selected.length + " 件收藏？"
      : "删除选中的 " + selected.length + " 条足迹？",
  );
}
onMounted(() => load());
</script>
<template>
  <div class="page-heading">
    <span class="eyebrow">个人中心</span>
    <h1>{{ favorite ? "我的收藏" : "浏览足迹" }}</h1>
    <p>
      {{
        favorite
          ? "按收藏时间排列。商品重新公开后可查看详情。"
          : "最多保留最近 500 件。关闭记录不删除已有足迹，也不影响匿名浏览统计。"
      }}
    </p>
  </div>
  <section class="panel" v-loading="loading">
    <form v-if="favorite" class="filters" @submit.prevent="load(1)">
      <el-input
        v-model="keyword"
        clearable
        placeholder="搜索收藏标题"
        maxlength="100"
      />
      <el-select
        v-model="intentType"
        clearable
        placeholder="全部意向"
        aria-label="收藏意向"
        ><el-option label="出售" value="SALE" /><el-option
          label="交换"
          value="EXCHANGE" /><el-option label="赠送" value="GIFT"
      /></el-select>
      <el-select
        v-model="status"
        clearable
        placeholder="全部状态"
        aria-label="收藏状态"
        ><el-option
          v-for="(label, key) in statuses"
          :key="key"
          :label="label"
          :value="key"
      /></el-select>
      <el-button type="primary" native-type="submit" :disabled="busy"
        >筛选收藏</el-button
      >
    </form>
    <div class="actions" v-else-if="!error">
      <el-switch
        :model-value="record"
        active-text="记录浏览足迹"
        :disabled="busy"
        @change="act(() => api(base + '/privacy', 'PUT', { enabled: !record }))"
      />
      <el-button
        text
        type="danger"
        :disabled="!total || busy"
        @click="
          act(() => api(base, 'DELETE'), '清空全部浏览足迹？此操作无法撤销。')
        "
        >清空全部</el-button
      >
    </div>
    <el-alert
      v-if="error"
      type="error"
      :title="error"
      :closable="false"
    /><el-button v-if="error" @click="load()">重新加载</el-button>
    <div v-else-if="items.length" class="actions">
      <el-checkbox
        :model-value="all"
        :indeterminate="picked.length > 0 && !all"
        @change="selectAll"
        >全选本页</el-checkbox
      >
      <el-button plain :disabled="busy || !picked.length" @click="batch"
        >{{ favorite ? "批量取消收藏" : "批量删除" }}（{{
          picked.length
        }}）</el-button
      >
      <small>共 {{ total }} 件</small>
    </div>
    <el-empty
      v-else-if="!loading"
      :description="favorite ? '暂无符合条件的收藏' : '暂无浏览足迹'"
    />
    <template v-for="(item, i) in items" :key="item.productId">
      <h3
        v-if="
          !favorite &&
          (!i || groupDate(items[i - 1].savedAt) !== groupDate(item.savedAt))
        "
      >
        {{ groupDate(item.savedAt) }}
      </h3>
      <article class="entry">
        <input
          type="checkbox"
          v-model="picked"
          :value="item.productId"
          :aria-label="'选择第' + (i + 1) + '件'"
        />
        <component
          :is="available(item) ? 'RouterLink' : 'div'"
          :to="available(item) ? '/products/' + item.productId : undefined"
          class="item"
        >
          <SecureImage
            v-if="available(item)"
            :src="item.coverImageUrl"
            :alt="item.title"
          />
          <div>
            <strong>{{
              available(item) ? item.title : "商品暂不可查看"
            }}</strong>
            <p v-if="available(item)">
              {{ tradePrice(item.price, item.intentType) }} ·
              {{ conditions[item.conditionCode] }} · {{ item.locationText }}
            </p>
            <small
              >{{ statuses[item.status] }} · {{ favorite ? "收藏" : "浏览" }}于
              {{ date(item.savedAt) }}</small
            >
          </div>
        </component>
        <div class="actions">
          <el-switch
            v-if="
              favorite &&
              ((available(item) && item.intentType === 'SALE') || item.alert)
            "
            :disabled="busy"
            active-text="降价提醒"
            :model-value="item.alert"
            @change="act(() => setAlert(item.productId, !item.alert))"
          />
          <ContactLink
            v-if="available(item)"
            :product="item.productId"
          /><FavoriteButton
            v-if="!favorite && available(item)"
            :id="item.productId"
            :saved="item.favorite"
            @change="(v) => (item.favorite = v)"
          />
          <el-button
            text
            type="danger"
            :disabled="busy"
            @click="act(() => removeItems(kind, [item.productId]))"
            >{{ favorite ? "取消收藏" : "删除足迹" }}</el-button
          >
        </div>
      </article></template
    >
    <el-pagination
      v-if="!error && total > 12"
      :current-page="page"
      :total="total"
      :page-size="12"
      layout="prev,pager,next"
      :pager-count="5"
      :disabled="busy"
      @current-change="load"
    />
  </section>
</template>
<style scoped>
.filters {
  display: grid;
  grid-template-columns: 2fr 1fr 1fr auto;
  gap: 10px;
  margin-bottom: 18px;
}
.actions,
.entry,
.item {
  display: flex;
  align-items: center;
  gap: 14px;
}
.actions {
  flex-wrap: wrap;
}
.entry {
  padding: 18px 0;
  border-top: 1px solid #e6ede7;
}
.entry input {
  accent-color: #286043;
  width: 18px;
  height: 18px;
}
.item {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}
.item .secure-image {
  width: 96px;
  height: 84px;
  flex: none;
  border-radius: 10px;
}
.item p,
small {
  font-size: 13px;
  color: #556f60;
  margin: 6px 0;
}
@media (max-width: 840px) {
  .entry {
    flex-wrap: wrap;
  }
  .entry .actions {
    width: 100%;
    justify-content: flex-end;
  }
  .item .secure-image {
    width: 66px;
    height: 68px;
  }
  .filters {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
