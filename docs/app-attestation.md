# App 签到加成：设备证明接口说明

App 签到时，后端要能确认一件事：这个请求来自一台真实手机上的、用我们的发布密钥签名的 NodeLoc app。确认之后再发 app 加成。

光看 bearer token 和 `NodeLoc/…` User-Agent 证明不了这一点，两者都能复制进脚本。能证明的是手机安全芯片里生成的一把密钥：
- **证书链：** 它的证书链由 Google 签发，证书里写着生成它的 app 包名和签名证书。
- **私钥：** 私钥离不开芯片。

一次绑定，每次签到签名：
1. 账号第一次在这台设备上签到时，app 生成密钥并把证书链交给后端登记。
2. 以后每次签到，app 用这把密钥签一个后端刚发的一次性挑战。

Android 端用的是 Key Attestation，运行时不依赖 Google Play 服务，GitHub 版也能用。但证书链必须追溯到 Google 的根：
- 出厂时由 Google 预置证明密钥的手机能通过。
- 没有 Google 认证的手机（例如部分华为机型）证书链到的是厂商自己的根，会被拒，这些用户拿不到加成。

上线后要看日志里这类拒绝有多少，再决定要不要认可某些厂商的根。iOS 端对应 App Attest，见第 6 节。

Android 端已实现：`app/src/main/java/com/nodeloc/app/core/network/AppAttestation.kt`，签名串的格式有单元测试 `AppAttestationTest` 固定住。

---

## 0. 总原则

- **证明失败不影响签到。** 证明缺失、校验不过、命中风控，签到照常成功并发普通积分，只是不发 app 加成。只有签到本身的原因（今天已签、限流）才让签到失败。
- **挑战接口就是总开关。** 客户端先请求挑战接口：
  - 返回 404 时，客户端本次运行内不再尝试，签到不带请求体，和现在完全一样。
  - 登记返回 `invalid_attestation` 或 `attestation_untrusted` 时，说明这台设备过不了，客户端 7 天内不再为这个账号尝试。
  - 其他错误只跳过这一次。
  - 后端上线前，或要紧急关掉这个功能时，让挑战接口返回 404 即可。
- **请求体严格校验的影响。** 现在 `POST /checkin` 多一个字段就返回 400。客户端只有拿到挑战之后才会在签到里带 `attestation` 字段，所以第 3 节的签到改动必须**不晚于**挑战接口上线。
- **风控数值放配置里。** 第 5 节只列需要哪些开关，不写具体数值。这份文档在公开仓库里，阈值写出来就等于告诉刷号的人怎么绕。

## 1. `POST /api/v1/app-attest/challenge`

需要登录。

```json
// 请求
{"purpose": "register"}        // 或 "checkin"

// 200
{"challenge": "q3Vb…", "expires_at": "2026-12-06T10:05:00Z"}
```

- `challenge`：32 字节随机数，base64url 编码，**不带填充**。
- 后端保存 `(challenge, user_id, purpose, expires_at, used)`，有效期 5 分钟，只能用一次。用过、过期、换了账号、`purpose` 不对，一律无效。
- 限流按用户计，比如每小时 10 次，正常使用一天只需要 1～2 次。
- `purpose` 不是这两个值时返回 400。

## 2. `POST /api/v1/app-attest/keys`：登记密钥

需要登录。每个账号在每台设备（每次安装）上登记一次。

客户端流程：
1. 请求 `purpose=register` 的挑战。
2. 生成 EC P-256 密钥，把挑战解码后的原始字节写进证书（`setAttestationChallenge`）。
3. 有 StrongBox 时用 StrongBox，没有就用 TEE。
4. 用新密钥对登记内容签名后提交。

```json
// 请求
{
  "platform": "android",
  "key_id": "base64url(sha256(SubjectPublicKeyInfo DER))，不带填充",
  "challenge": "第 1 步拿到的挑战原文",
  "certificate_chain": ["base64(DER) 叶子证书", "…中间证书…", "根证书"],
  "device_hint": "base64url(sha256(ANDROID_ID))，不带填充",
  "signature": "base64(DER 编码的 ECDSA 签名)"
}

// 201
{"key_id": "…", "status": "active"}
```

签名内容（UTF-8，冒号连接）：

```
nodeloc-attest:v1:register:<challenge>:<key_id>:<device_hint>
```

后端依次校验：

1. **挑战**：属于当前用户、`purpose=register`、没过期、没用过。校验后立即标记为已用。不管后面成不成功都标记，防止重放。
2. **证书链**：
   - **逐级签名：** 每张证书都由下一张签发。
   - **根证书：** 最后一张的公钥必须是 Google 硬件证明根证书之一。根证书以官方文档为准：<https://developer.android.com/privacy-and-security/security-key-attestation#root_certificate>。根有多把且会轮换，要按列表配置，不要写死一个。
   - **吊销：** 链上每张证书的序列号都不能出现在吊销列表 <https://android.googleapis.com/attestation/status> 里。这个列表每天缓存一次即可。
   - **有效期：** 不要因为叶子证书的有效期拒绝。很多设备在叶子证书里写的是占位日期。
3. **证明扩展**（叶子证书，OID `1.3.6.1.4.1.11129.2.1.17`，`KeyDescription`；ASN.1 结构见上面的官方文档）：
   - `attestationChallenge` 必须等于 `challenge` 经 base64url 解码后的字节。
   - `attestationSecurityLevel` 必须是 1（TEE）或 2（StrongBox）。0（Software）说明是模拟器或纯软件实现，不予登记，返回 400 `attestation_untrusted`。
   - `attestationApplicationId`（tag 709，在 `softwareEnforced` 里）：
     - `package_name` 必须在包名白名单里。
     - `signature_digests` 必须包含白名单里的签名摘要（见下表）。
   - `rootOfTrust`（tag 704，在 `hardwareEnforced`/`teeEnforced` 里）：
     - 标准是 `deviceLocked = true` 且 `verifiedBootState = 0`（Verified）。
     - 不满足时**仍然登记**，记 `status: "limited"`，不发加成，但留作风控参考。这类通常是解锁了 bootloader 或 root 过的手机。
4. **key_id**：等于 base64url(SHA-256(叶子证书的 `RawSubjectPublicKeyInfo`))。
5. **签名**：用叶子证书公钥验证上面的签名串，算法 ECDSA P-256 + SHA-256，签名是 DER 格式（Go 用 `ecdsa.VerifyASN1`）。
6. **唯一性**：`key_id` 全局唯一，已经绑在别的账号上的返回 409 `key_in_use`。

白名单（2026-12 取得）：

| 用途 | 包名 | 签名证书 SHA-256 |
|---|---|---|
| GitHub 发布版 | `com.nodeloc.app` | `c28ab4d91f49c22e885f13df0cd28bdaf72b369eff21b716d56219633511cfa2` |
| Google Play 版（Play 应用签名密钥） | `com.nodeloc.app` | `da4e4613b206f19a5c5193fb92be8623d798d768656161dc836b1bc0982b647e` |
| 调试版（只用于测试环境，**不要**放进生产配置） | `com.nodeloc.app.debug` | 各开发者本机 debug.keystore 的摘要，按需添加 |

Play 版是 Google 用 Play 应用签名密钥重新签名的，和 GitHub 版的摘要不一样，两个都要配。上表的摘要分别取自 GitHub Release v2.0.4 的 APK，以及从 Play 安装到真机上的 2.0.4。

错误码：

| 状态 | `error.code` | 含义 |
|---|---|---|
| 400 | `invalid_challenge` | 挑战无效、过期或已用 |
| 400 | `invalid_attestation` | 证书链、扩展或签名校验不过 |
| 400 | `attestation_untrusted` | 安全级别是 Software |
| 409 | `key_in_use` | key_id 已绑定其他账号 |
| 429 | `rate_limited` | 登记过于频繁 |

客户端登记失败时删除这把密钥，下次签到重新生成。

## 3. `POST /api/v1/checkin`：签到（改动）

请求体两种形式都要接受：

```json
{}                                                   // 现有形式，不变
{"attestation": {"key_id": "…", "challenge": "…", "signature": "…"}}
```

- `challenge` 来自 `purpose=checkin` 的挑战。
- `signature` 是对下面这个签名串的签名：

  ```
  nodeloc-attest:v1:checkin:<challenge>
  ```

后端处理顺序：
1. 照现在的逻辑签到。今天已签、限流等情况照旧返回 4xx。
2. 签到成功后，校验 `attestation`：
   - 挑战属于当前用户、`purpose=checkin`、有效、没用过，校验后标记为已用。
   - key 属于当前用户，且状态是 `active`。
   - 签名验证通过。
3. 按第 5 节的风控规则决定是否发加成。加成和签到积分写在**同一个事务**里。

响应在现有字段基础上增加两个：

```json
{
  "points": 15,          // 本次总共发放，含加成
  "balance": 1234,
  "day": "2026-12-06",
  "app_bonus": 5,        // 其中 app 加成；没有加成时省略或为 0
  "attestation": {"status": "ok"}   // 没带 attestation 时省略
}
```

`attestation.status` 的取值：

| 值 | 含义 | 客户端动作 |
|---|---|---|
| `ok` | 校验通过，已发加成 | 提示里显示加成 |
| `ineligible` | 校验通过，但风控不给加成（冷却期、设备账号数超限、账号门槛等） | 无 |
| `invalid` | 挑战或签名不对 | 无 |
| `key_unknown` | 这个账号下没有这把 key，或 key 已被吊销 | 删除本地密钥，下次重新登记 |

`ineligible` 不要在响应里写具体是哪条规则，原因只记在后端日志里。

## 4. 数据

```sql
CREATE TABLE app_attest_keys (
    key_id          text PRIMARY KEY,
    user_id         bigint NOT NULL REFERENCES users(id),
    platform        text NOT NULL,              -- android / ios
    device_hint     text,                       -- 已经是哈希，不要再存原文
    security_level  smallint,                   -- 1 TEE / 2 StrongBox
    boot_verified   boolean NOT NULL,           -- deviceLocked && Verified
    package_name    text NOT NULL,
    status          text NOT NULL,              -- active / limited / revoked
    created_at      timestamptz NOT NULL DEFAULT now(),
    last_used_at    timestamptz,
    revoked_at      timestamptz
);
CREATE INDEX ON app_attest_keys (user_id);
CREATE INDEX ON app_attest_keys (device_hint);
```

挑战存 Redis（带 TTL）或数据库都可以。另外建议在签到流水上记下 `key_id`，方便以后查账和追回。

`device_hint` 说明：它是 ANDROID_ID 的哈希。Android 8 起，ANDROID_ID 对同一签名密钥的 app 是固定的：
- 重装、清数据都不会变，只有恢复出厂才变。
- 密钥会随卸载丢失，所以靠它把新 key 关联回同一台设备。
- GitHub 版和 Play 版的签名不同，同一台手机上两个版本的 `device_hint` 也不同。

它本身不受硬件证明保护，但已经包含在登记签名里。在锁着 bootloader 的手机上，想伪造它就得改 app，改了 app 签名证书就对不上。

## 5. 风控开关（数值放后端配置，不写进公开文档）

| 开关 | 作用 |
|---|---|
| 新 key 冷却天数 | key 登记后若干天内不发加成。清数据或重装换新 key 都要重新等，刷号成本按天计 |
| 同 `device_hint` 每日加成账号数 | 一台手机每天只给有限个账号发加成 |
| 同 `device_hint` 累计绑定账号上限 | 超过后新绑的账号都是 `ineligible` |
| 每个账号的有效 key 数和换机冷却 | 防止一个账号在多台设备之间轮换 |
| 账号门槛 | 注册天数、信任等级不够的不发加成 |
| `limited` key 是否发加成 | 默认不发 |
| 加成到账方式 | 可以延迟几天才能转赠，或者单独记账，给追回留时间 |
| 吊销 | 管理员可以吊销 key（`status=revoked`），之后返回 `key_unknown` |

建议同时观察这些指标：
- 签到后当天没有其他活动的账号比例。
- 同一 IP 段或机房网络（ASN）里的账号集中度。
- 每个 `device_hint` 绑定的账号数分布。
- `invalid` 和 `attestation_untrusted` 的数量。

## 6. iOS（App Attest）

iOS 端已实现：iOS 仓库 `nodeloc/Core/AppAttestation.swift`。挑战接口、签名串格式、`status` 取值、404 开关、7 天退避和 Android 完全一样。不同的只有证明的形式：
- **Android：** 客户端自己签名。
- **iOS：** Apple 的 App Attest 签名。iOS 不直接签签名串，签的是签名串的 SHA-256，Apple 叫它 `clientDataHash`。

背景：
- 密钥由 Secure Enclave 生成，Apple 的服务器证明它属于我们的 App ID、运行在真机上。
- 模拟器和不支持的设备拿不到证明，按普通签到处理。
- App Attest 在运行时不需要额外的 entitlement：开发版自动用开发环境，TestFlight 和 App Store 版自动用生产环境。

### 6.1 登记 `POST /api/v1/app-attest/keys`

客户端流程：
1. 取 `purpose=register` 的挑战。
2. `DCAppAttestService.generateKey()` 生成密钥。
3. 调 `attestKey(keyId, clientDataHash)`，其中 `clientDataHash = SHA256(签名串)`。

```json
{
  "platform": "ios",
  "key_id": "base64url，不带填充：Apple keyId 的 32 字节（Apple 原样给的是标准 base64，客户端已转换）",
  "challenge": "挑战原文",
  "attestation_object": "base64（标准，带填充）：attestKey 返回的 CBOR",
  "device_hint": "base64url(sha256(identifierForVendor))，不带填充"
}
```

签名串和 Android 相同：

```
nodeloc-attest:v1:register:<challenge>:<key_id>:<device_hint>
```

后端按 Apple 文档 *Validating apps that connect to your server* 依次校验：

1. **挑战：** 和 Android 一样，属于当前用户、`purpose=register`、有效、没用过，校验后立即标记已用。
2. **解码：** 用 CBOR 解码 `attestation_object`，`fmt` 必须是 `apple-appattest`，`attStmt` 里有 `x5c`（凭证证书在前）和 `receipt`。
3. **证书链：** `x5c` 必须逐级验到 Apple App Attestation Root CA（内置，按公钥认）。
4. **nonce：** `clientDataHash = SHA256(签名串)`，`nonce = SHA256(authData ‖ clientDataHash)`。凭证证书扩展 OID `1.2.840.113635.100.8.2` 的内容是 `SEQUENCE { [1] EXPLICIT OCTET STRING }`，里面那 32 字节必须等于 `nonce`。
5. **key_id：** 凭证证书公钥（X9.62 未压缩点，65 字节）的 SHA-256 必须等于 `key_id` 解码后的 32 字节。
6. **authData：**
   - `rpIdHash` 等于 `SHA256(App ID)`。App ID 是 `JU847GN98N.com.nodeloc.app`。
   - `counter` 是 0。
   - `credentialId` 等于 `key_id` 的 32 字节。
   - `aaguid` 是 16 字节：
     - 生产环境是 `appattest` 后接 7 个 0x00。
     - 开发环境是 `appattestdevelop`。
     - 开发环境的值只在测试环境认可，作用和 Android 的调试包白名单一样。
7. **保存：** 存下公钥（凭证证书的 SubjectPublicKeyInfo，和 Android 存法一致）和 `counter=0`。`receipt` 可以存着，以后用来向 Apple 查风险分。

iOS 没有 bootloader 状态，登记成功的 key 一律是 `active`。错误码和 Android 相同。

认可的 App 用单独一组配置，一行「App ID 环境」，例如 `JU847GN98N.com.nodeloc.app production`。

**平台还不支持时，登记请返回 404，不要返回 400。** 客户端遇到 404 时，只在这次运行内停止尝试；遇到 400 `invalid_attestation` 时会退避 7 天。后端在 iOS 校验上线之前如果返回 400，iOS 用户在它上线后最多还要等 7 天才能拿到加成。

### 6.2 签到

请求体：

```json
{"attestation": {"key_id": "…", "challenge": "…", "assertion": "base64（标准）：generateAssertion 返回的 CBOR"}}
```

`assertion` 代替 Android 的 `signature`。客户端调 `generateAssertion(keyId, clientDataHash)`，其中 `clientDataHash = SHA256("nodeloc-attest:v1:checkin:<challenge>")`。

后端校验步骤：
1. **挑战和 key：** 和 Android 相同。key 必须属于当前用户，且没有被吊销。
2. **解码：** 用 CBOR 解码 `assertion`，得到 `signature`（DER 格式）和 `authenticatorData`。
3. **验签：** `nonce = SHA256(authenticatorData ‖ clientDataHash)`。签名是 ECDSA P-256 + SHA-256，**被签的数据是 `nonce` 本身**。所以 Go 里写 `ecdsa.VerifyASN1(pub, sha256(nonce), sig)`，相当于对 nonce 再做一次 SHA-256，这一点容易写错。
4. **rpIdHash：** `authenticatorData` 里的 `rpIdHash` 等于 `SHA256(App ID)`。
5. **计数器：** `authenticatorData` 里的 `counter` 必须严格大于上次保存的值，通过后更新。不递增说明断言被重放，返回 `invalid`。

之后的风控和加成和 Android 共用。

`device_hint` 是 `identifierForVendor` 的哈希：
- 同一开发者的 App 全部卸载后才会变。
- 重启后设备还没解锁时取不到，客户端这次就不带证明，不会编一个值，免得把不同设备当成同一台。

签到响应和 Android 相同，iOS 同样按 `key_unknown` 删掉本地记录。App Attest 的密钥无法删除，客户端只是不再使用它。

## 7. 上线顺序

1. 后端实现第 3 节：`/checkin` 接受 `attestation` 字段，并返回 `app_bonus` 和 `attestation`。这一步对现有客户端没有影响。
2. 后端实现第 1、2 节，先在测试环境配好调试版白名单。我们用调试包在真机上把登记、签到走通。
3. 生产环境打开挑战接口，加成数值先设小，观察一到两周的指标再调整。

## 8. 发帖设备（2026-12-07）

同一把设备证明密钥还用来证明「这一帖是从哪台设备、哪个 App 发的」：从 App 发的主题和回帖，网页和 App 在作者行「· 时间」后面显示一个小手机图标，
点开是「通过 nodeloc Android App 发布 · Pixel 8 · Android 15」。后端接口的说明在服务端仓库 `docs/specs/mobile-api.md`「发帖设备」。

1. 发帖前要一个挑战：`POST /api/v1/app-attest/challenge` `{"purpose":"post"}`。老后端不认识 `post`（400），这时不带设备照常发；404 表示功能关着，本次进程内不再尝试。
2. 还没登记密钥就先按第 2 节登记一把（和签到共用）。
3. 拼规范串，8 行用 `\n` 连接，末尾不加换行，UTF-8：

   ```
   nodeloc-post-device:v1
   <platform>       android（iOS 是 ios）
   <device_model>   和请求里一字不差：Build.MODEL；不以厂商名开头时前面加厂商名（Pixel 除外），如 Pixel 8、Samsung SM-S9280
   <os_version>     Android <Build.VERSION.RELEASE>，如 Android 15
   <app_version>    BuildConfig.VERSION_NAME
   <user_id>        发帖账号的数字 id（GET /api/v1/me，存在密钥旁边）
   <body_sha256>    请求里 raw 原样（toNativeMarkdown 之后的）UTF-8 的 SHA-256，64 位小写十六进制
   <challenge>      第 1 步的挑战原文
   ```

4. 用登记的密钥做 `SHA256withECDSA`（对规范串签，等于签它的 SHA-256），DER 签名 base64。iOS 用 `generateAssertion(keyId, clientDataHash: SHA-256(规范串))`。
5. 请求里带上 `client_device`：`{"platform","app_version","device_model","os_version","key_id","challenge","attestation"}`。

后端验过了才把设备记在帖子上，帖子 JSON 里返回 `posted_via`（`platform`、`device_model`、`os_version`、`app_version`）。
验不过、没带都照常发帖，客户端不用处理任何错误。三端共用的测试样例：android、Pixel 8、Android 15、2.3.0、账号 42、正文「你好，nodeloc」、
挑战 `Y2hhbGxlbmdl`，规范串的 SHA-256 是 `fd40d93dcd20baa2ba3fc4a20fe7c5c9062101249cf70d88e2160c9d53ab2a95`（`PostDeviceTest`）。

这里用的仍是第 0 节的 Key Attestation，不是 Play Integrity：github 版和很多国内手机没有 Google Play 服务。
