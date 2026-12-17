# 按课程配置雷达位置并在管理端内置地图选点

不同课程需要不同的模拟经纬度。雷达签到位置因此从“每个学生账号一个”扩展为“每个账号一个默认位置 + 按 `course_id` 关联的**课程雷达位置**”，保存在 `config.yaml` 的 `sign.course_radar_locations`；未匹配到课程专用位置的**签到任务**回退到原 `sign.radar_location`。

管理端不引入地图 SDK 或 API Key：用 WebView 加载随 APK 打包的 Leaflet 页面（`assets/map.html` 与本地 Leaflet），瓦片使用高德地图（国内可直连；OSM 瓦片在本机测试超时）。高德瓦片为 GCJ-02 坐标，页面内完成 WGS-84 ↔ GCJ-02 转换，保证写入配置的经纬度仍是 WGS-84；测试地点默认落在上海理工大学附近，用户通过拖动大头针或点击地图取点。
