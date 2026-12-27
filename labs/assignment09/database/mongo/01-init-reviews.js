// 作业9：创建 reviews 集合（$jsonSchema 校验器 + 索引），插入 11 条示例评论（其中 10 条带嵌套回复）。
// 运行：python scripts/init-mongo.py
//   等价于 docker exec bookstore-assignment9-mongo mongosh --quiet /scripts/01-init-reviews.js
// 注意：脚本会重建 bookstore_assignment9.reviews 集合，恢复为下面的示例数据（不影响其他数据库）。

db = db.getSiblingDB('bookstore_assignment9');

// ---------- 1. 文档结构：用 $jsonSchema 校验器把结构固定下来 ----------
// 评论人、打分、文本在顶层；对该评论的回复放在嵌套数组 replies 中，每个元素也是一个子文档。
// bookId / userId 与 MySQL 中 books.id / users.id 对应（BSON long），评论人用户名做快照，读评论时不必回查 MySQL。
const userRef = {
  bsonType: 'object',
  required: ['userId', 'username'],
  additionalProperties: false,
  properties: {
    userId: { bsonType: 'long', description: 'MySQL users.id' },
    username: { bsonType: 'string', minLength: 1, maxLength: 128 },
  },
};

const reviewSchema = {
  bsonType: 'object',
  required: ['bookId', 'bookTitle', 'reviewer', 'rating', 'content', 'createdAt', 'replies'],
  properties: {
    _id: { bsonType: 'objectId' },
    bookId: { bsonType: 'long', description: 'MySQL books.id' },
    bookTitle: { bsonType: 'string', description: '书名快照' },
    reviewer: userRef,                                                   // 评论人
    rating: { bsonType: 'int', minimum: 1, maximum: 5 },                 // 打分 1~5
    content: { bsonType: 'string', minLength: 1, maxLength: 2000 },      // 文本
    createdAt: { bsonType: 'date' },
    replies: {                                                           // 嵌套的回复数组
      bsonType: 'array',
      items: {
        bsonType: 'object',
        required: ['replyId', 'replier', 'content', 'createdAt'],
        additionalProperties: false,
        properties: {
          replyId: { bsonType: 'objectId' },
          replier: userRef,                                              // 回复人
          replyTo: { bsonType: 'string', description: '楼中楼：被回复者的用户名，可省略' },
          content: { bsonType: 'string', minLength: 1, maxLength: 1000 },
          createdAt: { bsonType: 'date' },
        },
      },
    },
  },
};

db.reviews.drop();
db.createCollection('reviews', {
  validator: { $jsonSchema: reviewSchema },
  validationLevel: 'strict',
  validationAction: 'error',
});

// 按书查评论（$match bookId）并按时间倒序展示；同一用户对同一本书只能评价一次。
db.reviews.createIndex({ bookId: 1, createdAt: -1 }, { name: 'idx_reviews_book_created' });
db.reviews.createIndex({ bookId: 1, 'reviewer.userId': 1 }, { name: 'uk_reviews_book_reviewer', unique: true });

// ---------- 2. 示例数据 ----------
const users = {
  demo: 1, admin: 2, alice: 3, bob: 4, carol: 5, dave: 6, erin: 7, frank: 8,
};
const books = {
  1: '深入理解计算机系统', 2: '小王子', 3: '算法导论', 4: '三体',
};
const who = (name) => ({ userId: NumberLong(String(users[name])), username: name });
const at = (text) => ISODate(text + '+08:00');
const reply = (replier, content, time, replyTo) => {
  const doc = { replyId: new ObjectId(), replier: who(replier), content, createdAt: at(time) };
  if (replyTo) doc.replyTo = replyTo;
  return doc;
};
const review = (bookId, reviewer, rating, content, time, replies) => ({
  bookId: NumberLong(String(bookId)),
  bookTitle: books[bookId],
  reviewer: who(reviewer),
  rating: NumberInt(rating),
  content,
  createdAt: at(time),
  replies,
});

const docs = [
  // 《三体》bookId=4：6 条评论，其中 5 条带回复，1 条暂无回复
  review(4, 'alice', 5, '黑暗森林法则第一次读到时后背发凉，宇宙社会学的两条公理推出的结论太震撼了。', '2026-11-20T09:12:00', [
    reply('bob', '同感，猜疑链那段是全书最精彩的推理。', '2026-11-20T10:03:00'),
    reply('demo', '看完评论刚下单，期待！', '2026-11-20T12:30:00'),
    reply('alice', '第一部节奏偏慢，坚持读到第二部就好了。', '2026-11-20T13:05:00', 'demo'),
  ]),
  review(4, 'bob', 4, '设定宏大，科学细节扎实；人物塑造略显单薄，但瑕不掩瑜。', '2026-11-21T20:40:00', [
    reply('carol', '程心这个角色争议确实很大。', '2026-11-21T21:15:00'),
    reply('bob', '是的，不过她代表了另一种价值选择。', '2026-11-21T21:32:00', 'carol'),
  ]),
  review(4, 'carol', 5, '三体游戏的章节很有想象力，用人列组成计算机那段印象最深。', '2026-11-22T08:05:00', [
    reply('admin', '感谢推荐，本店《三体》近期已补充库存。', '2026-11-22T09:00:00'),
  ]),
  review(4, 'dave', 3, '前半部分铺垫太长，物理名词偏多，对非理科读者不太友好。', '2026-11-23T15:20:00', [
    reply('alice', '可以先跳过一些技术描写，不影响理解主线。', '2026-11-23T16:01:00'),
    reply('erin', '建议配合广播剧一起听。', '2026-11-23T18:44:00'),
    reply('dave', '谢谢，试试看。', '2026-11-23T19:10:00', 'erin'),
    reply('frank', '第二部会好很多。', '2026-11-24T08:27:00'),
  ]),
  review(4, 'erin', 4, '读完对“给岁月以文明，而不是给文明以岁月”这句话感触很深。', '2026-11-24T22:13:00', [
    reply('frank', '这句话出自第三部，后劲很大。', '2026-11-25T07:50:00'),
    reply('erin', '对，第三部格局又上了一个台阶。', '2026-11-25T08:02:00', 'frank'),
  ]),
  review(4, 'frank', 2, '个人更偏好软科幻，这本对我来说太硬核了。', '2026-11-26T11:11:00', []),

  // 其他图书：每条都带回复
  review(1, 'alice', 5, '计算机专业必读书，配合 CMU 的 bomb lab、attack lab 等实验效果最好。', '2026-11-18T14:00:00', [
    reply('bob', 'bomb lab 卡了我一整个周末。', '2026-11-18T15:30:00'),
    reply('alice', '用 gdb 单步调试会快很多。', '2026-11-18T16:12:00', 'bob'),
  ]),
  review(1, 'dave', 4, '第六章存储器层次结构讲得非常清楚，缓存友好代码的例子很实用。', '2026-11-19T10:25:00', [
    reply('carol', '矩阵乘法循环顺序那个例子很经典。', '2026-11-19T11:40:00'),
  ]),
  review(2, 'carol', 5, '“你在你的玫瑰花身上耗费的时间，使得你的玫瑰花变得如此重要。”每次读都有新的体会。', '2026-11-17T21:00:00', [
    reply('erin', '小时候读和长大后读完全是两种感受。', '2026-11-17T22:18:00'),
  ]),
  review(2, 'bob', 4, '篇幅不长，适合睡前读，插图也很可爱。', '2026-11-25T23:05:00', [
    reply('demo', '准备买来送给朋友。', '2026-11-26T09:20:00'),
    reply('bob', '推荐买带原版插图的版本。', '2026-11-26T09:41:00', 'demo'),
  ]),
  review(3, 'erin', 4, '内容严谨全面，适合当参考书查阅；习题有一定难度。', '2026-11-16T19:30:00', [
    reply('frank', '第 15 章动态规划值得反复看。', '2026-11-16T20:05:00'),
  ]),
];

const result = db.reviews.insertMany(docs);

// ---------- 3. 回显结果 ----------
print(`insertMany acknowledged=${result.acknowledged}, insertedCount=${Object.keys(result.insertedIds).length}`);
print(`reviews total=${db.reviews.countDocuments()}, with nested replies=${db.reviews.countDocuments({ 'replies.0': { $exists: true } })}`);
print('indexes: ' + db.reviews.getIndexes().map((index) => index.name).join(', '));
print('validator: $jsonSchema, validationLevel=strict, validationAction=error');
