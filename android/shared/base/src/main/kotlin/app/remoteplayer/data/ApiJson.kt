package app.remoteplayer.data

import kotlinx.serialization.json.Json

/**
 * 解析服务端接口返回用的 JSON 设置，手机和电脑播放器共用。
 * 认不得的字段忽略（电脑端比手机新时不出错）；null 的列表、字段按默认值处理。
 * 接口样例见仓库根目录 testdata/api/，由 core 的 ApiContractTest 用这份设置解析。
 */
val ApiJson: Json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
