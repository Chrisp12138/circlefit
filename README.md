# circlefit

<p align="center">
  <img src="https://img.shields.io/badge/Java-11+-blue" alt="Java 11+">
  <img src="https://img.shields.io/badge/license-Apache%202.0-green" alt="Apache 2.0">
  <img src="https://img.shields.io/maven-central/v/io.github.chrisp12138/circlefit" alt="Maven Central">
</p>

**circlefit** finds the largest non-overlapping circles that fit inside a polygon while avoiding existing circular obstacles.

circlefit 是一个轻量 Java 几何库,解决"在多边形内放置不重叠的圆、避开已有圆形障碍物"的问题。

**典型场景**

| 场景 | 问题 |
|------|------|
| 环卫设施规划 | 区域内已有转运站,哪里还缺?新站服务半径最大能设多大? |
| 应急设施选址 | 消防站/医院服务圆覆盖盲区分析 |
| 通信基站 | 已有基站覆盖圆之外的弱覆盖区域 |
| 零售选址 | 门店服务圈内未覆盖的最大空隙 |
| 制造排样 | 异形板材内排样圆件 |

## 安装

```xml
<dependency>
    <groupId>io.github.chrisp12138</groupId>
    <artifactId>circlefit</artifactId>
    <version>0.1.0</version>
</dependency>
```

要求 Java 11 或更高版本。依赖:JTS + Proj4j。

## 快速上手

### WGS84 经纬度输入(推荐)

```java
double[][] boundary = {
    {116.35, 39.85}, {116.35, 39.95}, {116.45, 39.95}, {116.45, 39.85}
};

// 已有设施: lon, lat, 服务半径(米)
List<double[]> existing = List.of(
    new double[]{116.38, 39.91, 1000},
    new double[]{116.40, 39.925, 1000}
);

// 最小半径 500m, 网格分辨率 200m
List<double[]> result = CircleFit.wgs84(boundary, existing, 500, 200);

for (double[] circle : result) {
    double lon = circle[0];           // 推荐建设位置
    double lat = circle[1];
    double radiusMeters = circle[2];  // 最大安全服务半径(米)
}
```

### 投影坐标(米)输入

```java
CircleFit fitter = CircleFit.inMeters(
    new double[][]{{0, 0}, {1000, 0}, {1000, 1000}, {0, 1000}},
    List.of(new ExistingCircle(500, 500, 200)),
    100,   // minRadius (m)
    50     // gridResolution (m)
);
List<Circle> circles = fitter.fit();
```

### 参数说明

| 参数 | 单位 | 说明 |
|------|------|------|
| `minRadius` | 米 | 生成圆的最小半径;小于该半径的空隙直接忽略 |
| `gridResolution` | 米 | 候选网格间距。越小越精确、越慢;建议为 minRadius 的 1/4~1/2 |

## 返回值约定

- 圆按**半径降序**排列,第一个圆就是区域内最大空隙。
- 半径单位统一为**米**(无论输入是经纬度还是投影坐标)。
- 结果圆之间**互不重叠**,且与已有圆**保持 minRadius 以上的间距**。

## 算法

1. 多边形向内收缩 `minRadius`(buffer 负值),保证生成的圆完全在边界内。
2. 按 `gridResolution` 撒网格候选点,只保留落在收缩多边形内的点。
3. 对每个候选点计算最大可行半径 = min(到边界距离, 到每个已有圆的圆边距离)。
4. 贪心:优先队列反复取最大圆,放置后收缩周围候选点的半径,R-tree 加速障碍查询。

## 与同类工具对比

| | circlefit | JTS MaximumInscribedCircle | Esri Location-Allocation |
|---|---|---|---|
| 圆形障碍物 | ✅ | ❌ | ❌ |
| 多个圆输出 | ✅ | ❌(单圆) | ❌ |
| 依赖 | JTS + Proj4j | 仅 JTS | ArcGIS Network Analyst(商业) |
| 路网距离 | ❌ | ❌ | ✅ |
| 适合 | 覆盖缺口初筛 | 单一最大内嵌圆 | 精确选址优化 |

## 局限(诚实说明)

- **启发式算法**:贪心不是全局最优解,适合辅助决策/初筛,不是最终规划结论。
- **直线半径模型**:使用欧氏距离,不考虑路网、地形。需要路网级精确覆盖请使用 Esri Location-Allocation 或 OR-Tools 自行建模。
- **JTS buffer 精度**:极端细碎多边形(自交叉、超短边)可能有边界毛刺,建议输入前做 simplify。
- **超大规模性能**:候选点在 400 万级别(如 100km 区域 / 50m 网格)时,贪心放置阶段是主要瓶颈,整体耗时约 4~5 秒。这是当前算法设计下的实测水平;更快的实现需要维护"每个候选的已放置圆集合"增量结构,属于 0.2.x 的正式算法迭代。10km 级别 + 500m 网格下整体耗时在 300ms 以内,日常设施规划场景完全够用。

## License

Apache License 2.0
