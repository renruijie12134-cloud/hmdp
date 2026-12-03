// 体验页纯计算辅助方法，把采样和回执整理为可显示的信息。
export const cacheLayers = [
  { key: "scope", name: "请求内缓存" },
  { key: "jvm", name: "Caffeine" },
  { key: "memcache", name: "Memcache" },
  { key: "redis", name: "Redis" },
  { key: "mysql", name: "MySQL" },
];

// 汇总真实采样中的请求数、读取数及各类命中次数，不推断未出现的路径。
export function cacheSummary(samples) {
  const reads = samples.flatMap((sample) => sample.reads || []);
  const events = reads.flatMap((read) => read.events || []);
  return {
    requests: samples.length,
    reads: reads.length,
    scopeHits: events.filter(
      (event) => event.layer === "scope" && event.result === "hit",
    ).length,
    mysqlLoads: events.filter(
      (event) => event.layer === "mysql" && event.result === "load",
    ).length,
  };
}

export function readSource(read) {
  const source = (read.events || []).find(
    (event) => event.result === "hit" || event.result === "load",
  );
  return source
    ? cacheLayers.find((layer) => layer.key === source.layer)?.name ||
        source.layer
    : "未采样";
}

// 逐一核对事件 ID、店铺与持久回执状态，避免把其他访问的聚合结果当成本次完成。
export function receiptsComplete(ids, rows, shopId) {
  if (!ids.length || new Set(ids).size !== ids.length) return false;
  return ids.every((id) =>
    rows.some(
      (row) =>
        row.eventId === id &&
        row.state === "PERSISTED" &&
        String(row.shopId) === String(shopId),
    ),
  );
}

// 只统计本次事件集合中已持久化的匹配回执，并按事件号去重。
export function receiptCount(ids, rows, shopId) {
  return new Set(
    rows
      .filter(
        (row) =>
          ids.includes(row.eventId) &&
          row.state === "PERSISTED" &&
          String(row.shopId) === String(shopId),
      )
      .map((row) => row.eventId),
  ).size;
}

// 统一转为字符串比较订单号，兼容长整数以字符串返回的情况。
export function sameOrder(first, second) {
  return first != null && second != null && String(first) === String(second);
}

export function orderStatus(order) {
  return (
    {
      1: "待付款",
      2: "已领取 / 待核销",
      3: "已核销",
      4: "已取消",
      5: "退款中",
      6: "已退款",
    }[Number(order?.status)] || "状态待确认"
  );
}
