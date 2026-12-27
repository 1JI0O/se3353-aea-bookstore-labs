// 作业9 · 聚合管道：计算某本书的总平均分，并用 $unwind 展开 replies，统计所有回复的总数量。
// 运行（默认 bookId=4《三体》）：
//   docker exec bookstore-assignment9-mongo mongosh --quiet --eval "var bookId = 4" /scripts/02-aggregate-book-stats.js
// 后端 ReviewAggregations.bookStats(bookId) 用 Spring Data MongoDB 生成与此完全相同的管道。

db = db.getSiblingDB('bookstore_assignment9');
const targetBookId = typeof bookId === 'undefined' ? 4 : bookId;

const pipeline = [
  // ① $match：只保留目标图书的评论（可使用 idx_reviews_book_created 索引）
  { $match: { bookId: targetBookId } },

  // ② $unwind：replies 数组中的每条回复展开为一行；
  //    preserveNullAndEmptyArrays 让“没有回复”的评论也保留一行，不会从平均分里消失
  { $unwind: { path: '$replies', preserveNullAndEmptyArrays: true } },

  // ③ $group（按评论 _id）：把展开后的多行收拢回一条评论，取回评分，
  //    并数出这条评论展开出了几条回复（replies 为子文档才计 1，被保留的空行计 0）
  {
    $group: {
      _id: '$_id',
      rating: { $first: '$rating' },
      replyCount: { $sum: { $cond: { if: { $eq: [{ $type: '$replies' }, 'object'] }, then: 1, else: 0 } } },
    },
  },

  // ④ $group（整本书）：每条评论的评分只参与一次平均 → 总平均分；累加回复数 → 回复总数
  {
    $group: {
      _id: null,
      reviewCount: { $sum: 1 },
      averageRating: { $avg: '$rating' },
      totalReplies: { $sum: '$replyCount' },
    },
  },

  // ⑤ $project：整理输出字段，平均分保留两位小数
  {
    $project: {
      _id: 0,
      bookId: { $literal: targetBookId },
      reviewCount: 1,
      averageRating: { $round: ['$averageRating', 2] },
      totalReplies: 1,
    },
  },
];

// 每个阶段打印一行，便于在一屏内看清完整管道
print(`// bookId = ${targetBookId}（${db.reviews.findOne({ bookId: targetBookId })?.bookTitle ?? '暂无评论'}）`);
print('db.reviews.aggregate([');
pipeline.forEach((stage, i) => print(`  ${EJSON.stringify(stage)}${i < pipeline.length - 1 ? ',' : ''}`));
print('])');
print('');
print('// 运行结果');
printjson(db.reviews.aggregate(pipeline).toArray());
