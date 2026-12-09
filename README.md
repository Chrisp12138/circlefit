# circlefit

Finds the largest non-overlapping circles that fit inside a polygon while avoiding existing circular obstacles.

circlefit 是一个轻量 Java 几何库,解决"在多边形内放置不重叠的圆、避开已有圆形障碍物"的问题。典型场景:设施选址覆盖缺口分析(环卫、应急、基站、门店)、板材排样、气泡图布局。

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
    double lon = circle[0];
    double lat = circle[1];
    double radiusMeters = circle[2];  // 推荐建设位置与最大服务半径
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

## 算法

1. 多边形向内收缩 `minRadius`(buffer 负值),保证生成的圆完全在边界内。
2. 按 `gridResolution` 撒网格候选点,只保留落在收缩多边形内的点。
3. 对每个候选点计算最大可行半径 = min(到边界距离, 到每个已有圆的圆边距离)。
4. 贪心:优先队列反复取最大圆,放置后收缩周围候选点的半径,R-tree 加速障碍查询。

## 局限(诚实说明)

- **启发式算法**:贪心不是全局最优解,适合辅助决策/初筛,不是最终规划结论。
- **直线半径模型**:使用欧氏距离,不考虑路网、地形。需要路网级精确覆盖请使用 Esri Location-Allocation 或 OR-Tools 自行建模。
- **JTS buffer 精度**:极端细碎多边形(自交叉、超短边)可能有边界毛刺,建议输入前做 simplify。

## License

Apache License 2.0
