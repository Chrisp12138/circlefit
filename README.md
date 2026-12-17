# CircleFit

[![CI](https://github.com/Chrisp12138/circlefit/actions/workflows/ci.yml/badge.svg)](https://github.com/Chrisp12138/circlefit/actions/workflows/ci.yml)
[![Java 11+](https://img.shields.io/badge/Java-11%2B-blue)](pom.xml)
[![License](https://img.shields.io/badge/License-Apache%202.0-green)](LICENSE)

CircleFit 在一个简单多边形里寻找一组**互不重叠的内嵌圆**。给定边界、已有圆形障碍物、最小半径和网格间距，每次放置当前网格上可容纳的最大圆，直到没有可用网格点。

适合寻找已有服务圈之间的空隙、筛选设施候选位置、进行圆形零件排样初估。比如给定一个街区和现有设施的服务半径，可以先找出还容得下 500 米服务圈的位置，再结合用地、人口和通行条件筛选。

[快速上手](#快速上手) · [参数与返回值](#参数与返回值) · [布点图解](#布点图解) · [算法原理](#算法原理) · [选型与局限](#选型与局限) · [性能与验证](#性能与验证) · [构建与发布](#构建与发布)

## 快速上手

需要 Java 11 或更新版本。运行时依赖 JTS Core 1.20.0 和 Proj4J 1.3.0。源码版本为 `0.1.0`。首次发布前，先在项目根目录执行 `mvn clean install` 安装到本地 Maven 仓库，再在使用方加入依赖。可在 [Maven Central](https://central.sonatype.com/artifact/io.github.chrisp12138/circlefit) 查询公开版本。

```xml
<dependency>
    <groupId>io.github.chrisp12138</groupId>
    <artifactId>circlefit</artifactId>
    <version>0.1.0</version>
</dependency>
```

### 米制坐标

有本地投影坐标、平面图或加工坐标时，直接使用 `inMeters`。以下代码可以保存为 `MeterExample.java` 运行。

```java
import io.github.circlefit.Circle;
import io.github.circlefit.CircleFit;
import io.github.circlefit.ExistingCircle;
import java.util.List;

public class MeterExample {
    public static void main(String[] args) {
        double[][] boundary = {{0, 0}, {1000, 0}, {1000, 1000}, {0, 1000}};
        List<ExistingCircle> obstacles = List.of(new ExistingCircle(500, 500, 200));
        CircleFit fitter = CircleFit.inMeters(boundary, obstacles, 100, 50);
        List<Circle> circles = fitter.fit();
        for (Circle circle : circles) {
            System.out.printf("(%.2f, %.2f) r=%.2f m%n",
                    circle.getX(), circle.getY(), circle.getRadius());
        }
    }
}
```

这个正方形中央已有一个半径 200 米的圆。输出 4 个圆，首个圆心为 `(225, 225)`，半径约 188.91 米。只需要一个候选位置时，先判断 `circles.isEmpty()` 再读取 `circles.get(0)`。当前 `fit()` 会计算整组结果。

### WGS84 经纬度

输入顺序为**经度、纬度**，障碍圆第三项为以米计的半径。以下代码可以保存为 `GeographicExample.java` 运行。

```java
import io.github.circlefit.CircleFit;
import java.util.List;

public class GeographicExample {
    public static void main(String[] args) {
        double[][] boundary = {
            {116.35, 39.85}, {116.35, 39.95}, {116.45, 39.95}, {116.45, 39.85}
        };
        List<double[]> existing = List.of(
                new double[]{116.38, 39.91, 1000},
                new double[]{116.40, 39.925, 1000});
        List<double[]> result = CircleFit.wgs84(boundary, existing, 500, 200);
        for (double[] circle : result) {
            System.out.printf("lon=%.6f lat=%.6f r=%.2f m%n",
                    circle[0], circle[1], circle[2]);
        }
    }
}
```

`wgs84` 会先展开跨越 ±180° 的局部经度，以范围中心选择一个 UTM 投影带，将边界与障碍圆心投影到同一平面，布点后再反算经纬度。半径保留投影米值。输入应满足以下条件。

- 经度在 `[-180, 180]`、纬度在 `[-80, 84]` 内。边界和所有障碍圆心经度与所选中央经线的最短角差均不得超过 6°。超出范围会抛出 `IllegalArgumentException`。
- 适用于局部区域。大跨度、极区或有严格实地距离要求的项目，应自行选择合适的坐标系和误差裕度，投影后调用 `inMeters`。
- GCJ-02、BD-09 等坐标需先统一到 WGS84。库内不执行这些坐标系之间的转换。

## 参数与返回值

| 参数 | 约定 |
|---|---|
| `boundary` | 一个无孔简单多边形的外环，至少 3 个不同的有效顶点，允许首尾重复。坐标必须有限，不接受自交和零面积 |
| `obstacles` | 已有圆，半径非负且有限。`null` 或空列表表示没有障碍物。圆心在区域外、圆周伸入区域的障碍物也会参与计算 |
| `minRadius` | 新圆的最小半径，必须为有限正数，允许半径恰好等于它 |
| `gridResolution` | 相邻网格点的距离，必须为有限正数。可从最小半径的 1/4 到 1/2 开始试算，再按精度和内存调整 |
| 返回值 | 半径非递增。半径相等时优先选择投影横坐标更小、再纵坐标更小的点。没有可行网格点时返回空列表 |

**允许相切。** `minRadius` 仅限制新圆大小。若要求新圆与已有设施的服务圈之间至少保留 50 米净距，传入障碍半径时加 50 米即可。这不会增加新圆之间的间距。边界退让、相邻新圆额外净距需要单独建模。

`inMeters` 构建时复制边界和障碍物，每次 `fit()` 都使用独立的候选数组、堆和索引。同一个 fitter 可以重复或并发调用，调用之间不会自动累积已放置的圆。下一批要避开上批结果时，将这些圆转成 `ExistingCircle` 加入下一次输入。并发计算会分别占用工作内存。

## 布点图解

矩形场地为 230 m × 200 m，网格间距 10 m，最小半径 20 m。以左下角为原点，依次放入 A、B、C。

![布点尺寸图。A 的半径为 95 米，B 从 35 米缩小到 27.07 米后与 A 相切，C 的半径为 25 米](docs/inscribed-circles.svg)

虚线表示 B 的初始半径上限。放入 A 后，$r_B=\min(35,\sqrt{100^2+70^2}-95)\approx27.07$ m，仍大于 20 m，因此 B 可继续参与选择。

## 算法原理

### 1. 在原始边界内生成网格

设原多边形为 $P$，最小半径为 $m$，网格间距为 $h$。若外接矩形任一边短于 $2m$，则无法容纳合格圆。对于长度为 $L$、起点为 $a$ 的每一轴，按下式对称排列网格点。

$$
n = \max\left(1,\left\lceil\frac{L-2m}{h}\right\rceil\right),
\qquad x_j=a+\frac{L-(n-1)h}{2}+jh,\quad 0\le j<n
$$

恰好只够容纳直径 $2m$ 的轴仍有一个中点。两个轴的笛卡尔积给出待检查位置。凹多边形先用 JTS 点定位索引排除外部点，再查询原始外环的最近距离。轴对齐矩形可直接取到四条边的最短距离。

例如边长 300 米的正方形，$m=100$ 米、$h=20$ 米时包含网格点 $(150,150)$。这个点到原始边界的距离为 150 米，因此可以放入半径 150 米的圆。若先将多边形内缩 100 米，再量到内缩边界的距离，就只剩 50 米，导致漏放。直接计算原始距离也保留了狭窄通道两端的可用区域。

### 2. 计算每个圆心的可行半径

记已有障碍物为 $O$，已放置的新圆集合为 $S$，每个圆由圆心 $c$ 和半径 $r$ 表示。对多边形内部点 $p$，令空集合的最小值为正无穷。

$$
R(p,S)=\min\left(
d(p,\partial P),\
\min_{(c,r)\in O\cup S}\{\lVert p-c\rVert_2-r\}
\right)
$$

第一项保证内嵌，第二项保证与所有圆互不重叠。只有 $R(p,S)\ge m$ 的点能成为下一圆心。圆心在障碍物内部时第二项为负，直接排除。

初始计算用 STRtree 存储障碍圆的外接矩形。以边界距离为当前上界，查询候选圆外接矩形相交的障碍物，再按欧氏距离精算。外接矩形不相交的障碍物无法进一步降低上界。

### 3. 选择最大圆并更新邻域

每个网格点有一个固定编号。索引最大堆记录编号，反向位置数组记录编号在堆中的位置。放置圆 $(p^*,r^*)$ 后，将该点停用，并更新其他点。

$$
R_{\text{new}}(p)=\min\left(R_{\text{old}}(p),\ \lVert p-p^*\rVert_2-r^*\right)
$$

更新后的半径只可能减小。对变小的元素执行向下调整，同一个点在堆中始终只有一个位置。只要新半径仍达到 $m$，它就可以参与后续选择。

为什么只检查邻域？放置时所有剩余点满足 $R_{\text{old}}(p)\le r^*$。若圆心距离至少为 $2r^*$，则新净距至少为 $r^*$，原半径仍然可用。因此只需扫描覆盖该范围的网格窗口，再按实际距离筛选。

### 4. 保证与误差

- 每一步选择**当前网格**上的最大可行圆，输出半径不会上升。每次至少停用一个位置，因此有限网格上必然终止。
- 结束时，保持已放置圆不动，当前网格上无法再增加一个半径至少为 $m$ 的圆。网格之外仍可能有可行位置，移动前面的圆也可能获得更高覆盖率。
- 对第一圆，边界距离及各障碍净距都是 1-Lipschitz 函数，取最小值仍保留这一性质。若连续最优圆心距离某个可行网格点为 $\delta$，则网格首圆的半径损失至多为 $\delta$。普通方格内部到最近网格点的距离至多为 $h/\sqrt{2}$，该点还须满足多边形和最小半径条件。临界小孔隙可能完全错过网格。
- 所有几何判定使用双精度投影坐标。相切处有浮点误差，实地使用还需考虑投影和测量误差。

### 复杂度与内存

设外接矩形网格总数为 $G$，初始可行点数为 $N$，障碍数为 $M$，多边形边数为 $E$，所有放置步骤累计扫描 $V$ 个网格位置，实际降低半径或停用的次数为 $U$。

| 阶段 | 成本 |
|---|---|
| 初始筛选 | 逐点判断边界和障碍物。矩形边距计算为 $O(1)$。一般多边形与障碍索引的查询成本取决于空间分布，退化时可遍历全部边和障碍 |
| 建堆 | $O(N)$ |
| 贪心更新 | $O(V+U\log(N+1))$。单次邻域可能覆盖整个网格 |
| 工作空间 | $O(G+E+M)$，另加结果列表。半径、堆编号和反向位置三个主数组共约 $16G$ 字节 |

100 km × 100 km、最小半径 1 km、间距 50 m 时，实际网格为 $1960^2=3\,841\,600$ 点，三个主数组约 58.6 MiB。这个数字不含 JVM、坐标轴数组、空间索引和结果。间距减半，二维网格内存通常接近四倍。稀疏或狭长多边形也按外接矩形分配，若网格过大应先增大间距。

## 选型与局限

| 需求 | 建议 |
|---|---|
| 一组彼此不重叠、需要避开已有圆的候选位置 | CircleFit。适合几何初筛和可解释的逐步放置 |
| 只求一个高精度最大内嵌圆，边界可以有孔 | JTS `MaximumInscribedCircle`，按容差细化搜索 |
| 固定大小的地理单元、区域索引和统计汇总 | H3。六边形网格可用于统计，若要求内嵌圆仍需验证边界和净距 |
| 有道路网络、需求权重、预算或站点数量约束 | 使用位置分配模型，如 ArcGIS Location-Allocation，或构造距离矩阵后用优化求解器建模 |

当前接口接受单个无孔外环。对于彼此独立的多块用地，可按块调用并传入相关障碍。库没有优化全局圆数、总覆盖面积或实际服务人口。要求固定半径时，也不能直接把输出圆统一缩小并期望得到最密排布。

## 性能与验证

### 100 公里样例

在 Windows、AMD Ryzen 5 9600X、JDK 21.0.11、最大 Java 堆 3 GiB 环境下，将旧提交 `9a62689` 与当前实现分别放进独立 JVM，各连续运行 3 次，计时覆盖 `CircleFit.inMeters(...).fit()`。输入为 100 km × 100 km 的正方形、最小半径 1 km、50 m 网格。使用 `new Random(42)` 生成 20 个障碍，圆心均匀分布在正方形内，半径在 $[500,1500)$ 米之间。

| 指标 | `9a62689` | 当前实现 |
|---|---:|---:|
| 三次耗时（毫秒） | 5176.8 / 5239.3 / 5253.7 | 538.3 / 443.9 / 465.0 |
| 中位耗时（毫秒） | 5239.3 | 465.0 |
| 新圆数 | 153 | 128 |
| 新圆总面积 / 原正方形面积 | 69.63% | 91.88% |
| 结果中相邻半径逆序次数 | 51 | 0 |
| 放置结束后仍能容纳最小圆的网格点数 | 471,962 | 0 |
| 剩余位置最大可补圆半径（米） | 6362.90 | 无可补圆 |

两个版本均按原始边界重新检查全部 3,841,600 个网格点。剩余点之间可能相互冲突，剩余点数不能解释为可同时增加的圆数。覆盖率分母含已有障碍物占用的面积，分子只计新放置的圆。这次修复消除了边界重复扣减和候选失效问题，较大的圆得以保留，所以圆数减少的同时，新圆总面积增加。

上述时间仅对应这个矩形和这台机器。一般多边形需要额外的点定位和边界查询，障碍物分布、网格尺度、JVM 预热也会影响结果。当前仓库测试只运行当前实现，不会把历史运行时间当作本次实测值。

### 复现与回归

```shell
mvn -B -ntp clean verify
mvn -B -ntp -Dtest=CircleFitPerformanceTest test
```

- [几何回归测试](src/test/java/io/github/circlefit/CircleFitTest.java) 包括恰好相切、狭窄通道、半径缩小后再次入选、区域外障碍物、跨日期变更线和非法输入。100 组固定种子小网格逐轮重算所有点，将完整输出序列与索引堆结果比较。
- [大区域测试](src/test/java/io/github/circlefit/CircleFitPerformanceTest.java) 包括 50 米网格配 20 个障碍，以及 500 米网格配 200 个障碍。输出耗时、圆数和面积占比，并在计时结束后独立检查内嵌、重叠、半径顺序和剩余可行点。CI 按几何正确性验收，耗时供观察。

## 构建与发布

正常使用和贡献只需执行 `mvn clean verify`。普通构建不启用发布配置，也不需要签名密钥或 Central 令牌。

- [CI](.github/workflows/ci.yml) 在主分支推送和合并请求时使用 Java 11、17、21 构建并运行测试，也支持手动触发。
- [Release](.github/workflows/release.yml) 由 `v` 开头的标签触发。发布前先运行 CI，检查源仓库、触发者、Maven 坐标，以及标签与正式版本是否匹配。例如 POM 为 `0.1.0` 时对应 `v0.1.0`。
- 发布使用 Java 17 和独立的 [Maven 设置](.github/settings-circlefit.xml)，服务器 ID 为 `circlefit-central`。仓库 Secrets 中的 `MAVEN_CENTRAL_USERNAME` 与 `MAVEN_CENTRAL_TOKEN` 分别对应 Central Portal 的令牌用户名和令牌密码。
- `CIRCLEFIT_GPG_PRIVATE_KEY` 与 `CIRCLEFIT_GPG_PASSPHRASE` 仅用于签名。POM 固定签名公钥指纹为 `70C06461C33AF299D8114681B90628DE0A3E7C0C`。发布工作流签署 POM、主 JAR、源码与 Javadoc，等待 Central 确认发布完成。

## License

[Apache License 2.0](LICENSE)
