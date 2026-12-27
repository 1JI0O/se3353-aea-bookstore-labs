// 作业9 · 管道核对：中间结果、$size 交叉验证、错误写法对比、索引使用情况、全部图书概览。
// 运行：docker exec bookstore-assignment9-mongo mongosh --quiet /scripts/03-pipeline-checks.js
// 只看部分小节：--eval "var sections = [1, 2, 3]"

db = db.getSiblingDB('bookstore_assignment9');
const targetBookId = typeof bookId === 'undefined' ? 4 : bookId;
const line = (title) => print(`\n===== ${title} =====`);
// sections 可由 --eval 传入；未传入时输出全部小节（show 是 mongosh 内置命令，所以函数名用 wanted）
const wanted = (n) => typeof sections === 'undefined' || sections.includes(n);

if (wanted(1)) {
  // 与 02-aggregate-book-stats.js 相同的前三个阶段，额外带上评论人，便于逐条核对
  line(`1. 第①~③阶段的中间结果（bookId=${targetBookId}，每条评论一行）`);
  printjson(db.reviews.aggregate([
    { $match: { bookId: targetBookId } },
    { $unwind: { path: '$replies', preserveNullAndEmptyArrays: true } },
    {
      $group: {
        _id: '$_id',
        reviewer: { $first: '$reviewer.username' },
        rating: { $first: '$rating' },
        replyCount: { $sum: { $cond: { if: { $eq: [{ $type: '$replies' }, 'object'] }, then: 1, else: 0 } } },
      },
    },
    { $project: { _id: 0, reviewer: 1, rating: 1, replyCount: 1 } },
    { $sort: { reviewer: 1 } },
  ]).toArray());
}

if (wanted(2)) {
  line('2. 交叉验证：不展开数组，直接用 $size 数组操作符统计');
  printjson(db.reviews.aggregate([
    { $match: { bookId: targetBookId } },
    {
      $group: {
        _id: '$bookId',
        reviewCount: { $sum: 1 },
        averageRating: { $avg: '$rating' },
        totalReplies: { $sum: { $size: '$replies' } },
      },
    },
    { $project: { _id: 0, bookId: '$_id', reviewCount: 1, averageRating: { $round: ['$averageRating', 2] }, totalReplies: 1 } },
  ]).toArray());
}

if (wanted(3)) {
  line('3. 对比：$unwind 后直接 $group 求平均（错误写法）');
  print('// 没有回复的评论被 $unwind 丢弃；有 n 条回复的评论，评分被重复计算 n 次');
  printjson(db.reviews.aggregate([
    { $match: { bookId: targetBookId } },
    { $unwind: '$replies' },
    {
      $group: {
        _id: '$bookId',
        rowsAfterUnwind: { $sum: 1 },
        wrongAverageRating: { $avg: '$rating' },
      },
    },
    { $project: { _id: 0, rowsAfterUnwind: 1, wrongAverageRating: { $round: ['$wrongAverageRating', 2] } } },
  ]).toArray());
}

if (wanted(4)) {
  line('4. $match 是否使用索引（explain）');
  const plan = db.reviews.explain('executionStats').aggregate([
    { $match: { bookId: targetBookId } },
    { $unwind: { path: '$replies', preserveNullAndEmptyArrays: true } },
  ]);
  // 只看最终选中的计划（winningPlan），rejectedPlans 中的候选索引不算
  const findKey = (node, key) => {
    if (!node || typeof node !== 'object') return undefined;
    if (key in node) return node[key];
    for (const value of Object.values(node)) {
      const hit = findKey(value, key);
      if (hit !== undefined) return hit;
    }
    return undefined;
  };
  const winning = findKey(plan, 'winningPlan');
  const stages = [];
  let indexName;
  (function walk(node) {
    if (Array.isArray(node)) { node.forEach(walk); return; }
    if (node && typeof node === 'object') {
      if (typeof node.stage === 'string') stages.push(node.stage);
      if (typeof node.indexName === 'string' && !indexName) indexName = node.indexName;
      Object.values(node).forEach(walk);
    }
  })(winning);
  const stats = findKey(plan, 'executionStats');
  printjson({
    winningPlanStages: stages,
    indexName,
    totalKeysExamined: stats.totalKeysExamined,
    totalDocsExamined: stats.totalDocsExamined,
    documentsInCollection: db.reviews.countDocuments(),
  });
}

if (wanted(5)) {
  line('5. 全部图书概览（按平均分降序）');
  printjson(db.reviews.aggregate([
    {
      $group: {
        _id: '$bookId',
        bookTitle: { $first: '$bookTitle' },
        reviewCount: { $sum: 1 },
        averageRating: { $avg: '$rating' },
        totalReplies: { $sum: { $size: '$replies' } },
      },
    },
    { $project: { _id: 0, bookId: '$_id', bookTitle: 1, reviewCount: 1, averageRating: { $round: ['$averageRating', 2] }, totalReplies: 1 } },
    { $sort: { averageRating: -1, bookId: 1 } },
  ]).toArray());
}

if (wanted(6)) {
  line('6. $jsonSchema 校验器拒绝不合规的文档');
  const validReview = () => ({
    bookId: NumberLong('4'), bookTitle: '三体', reviewer: { userId: NumberLong('1'), username: 'demo' },
    rating: NumberInt(5), content: '校验测试', createdAt: new Date(), replies: [],
  });
  const invalidCases = [
    ['rating = 6（超出 1~5）', (doc) => { doc.rating = NumberInt(6); }],
    ['缺少 replies 数组', (doc) => { delete doc.replies; }],
    ['回复缺少 replier', (doc) => { doc.replies = [{ replyId: new ObjectId(), content: '无名回复', createdAt: new Date() }]; }],
  ];
  for (const [label, breakIt] of invalidCases) {
    const doc = validReview();
    breakIt(doc);
    try {
      db.reviews.insertOne(doc);
      db.reviews.deleteOne({ _id: doc._id });
      print(`${label}: 意外写入成功`);
    } catch (error) {
      print(`${label}: 被拒绝，code=${error.code}，${error.message}`);
    }
  }
}
