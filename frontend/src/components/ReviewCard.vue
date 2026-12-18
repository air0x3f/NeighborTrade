<script setup lang="ts">
import { dims, tags, type Detail } from "../core/community";
import { date } from "../core/display";
defineProps<{ detail: Detail }>();
</script>
<template>
  <article class="nt-review">
    <div class="nt-line">
      <el-rate
        disabled
        :model-value="detail.rating"
        :aria-label="detail.rating + ' 星'"
      /><small>{{ date(detail.createdAt) }}</small>
    </div>
    <div class="nt-line">
      <template v-for="(name, key) in dims" :key="key"
        ><small v-if="detail[key]"
          >{{ name }} {{ detail[key] }} 星</small
        ></template
      >
    </div>
    <div class="nt-line">
      <el-tag v-for="tag in detail.tags" :key="tag" effect="plain">{{
        tags[tag]
      }}</el-tag>
    </div>
    <p v-if="detail.content">{{ detail.content }}</p>
    <div v-for="kind in ['reply', 'addendum'] as const" :key="kind">
      <blockquote v-if="detail[kind]">
        <strong>{{ kind === "reply" ? "回复" : "追加评价" }}</strong> ·
        {{ date(detail[kind]?.createdAt) }}
        <p>{{ detail[kind]?.body }}</p>
      </blockquote>
    </div>
  </article>
</template>
