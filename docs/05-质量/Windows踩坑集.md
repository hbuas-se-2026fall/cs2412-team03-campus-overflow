# Windows 开发环境踩坑集

> 这一页只记**真实踩过、并且已经写进代码或脚本**的坑。
> 每条都写清「现象 → 根因 → 做法」，方便下一个人五分钟解决而不是半小时。

## 1. PowerShell 5.1 把无 BOM 的 UTF-8 当 ANSI，中文注释直接解析崩

- **现象**：脚本报一堆 `Missing closing ')'`、`字符串缺少终止符`，行号却指向完全正常的行。
- **根因**：Windows PowerShell 5.1 用系统 ANSI 代码页（中文机器是 GBK）读 `.ps1`，文件若是无 BOM 的 UTF-8，中文会被拆成乱码字节。
- **做法**：所有 `.ps1` 存成 **UTF-8 with BOM**。`scripts/ci-local.ps1` 就是带 BOM 的，改它的时候别让编辑器把 BOM 去掉。

## 2. Java 源码带 BOM 导致 `javac` 报「非法字符: '\ufeff'」

- **现象**：`javac` 报 `非法字符: '\ufeff'` 或 `需要 class、interface 或 enum`。
- **根因**：PowerShell 的 `Set-Content -Encoding utf8`（在 5.1 下）**会加 BOM**，而 `javac` 不认 BOM。
- **做法**：`.java` 一律用 UTF-8 **无 BOM** 写入：

```powershell
[System.IO.File]::WriteAllText($path, $text, (New-Object System.Text.UTF8Encoding($false)))
```

## 3. Maven 多模块单独跑测试报「找不到 artifact」

- **现象**：`mvn -pl co-qa/co-qa-application test` 报 `Could not find artifact co-identity-api:jar:0.1.0-SNAPSHOT`。
- **根因**：依赖模块没装进本地仓库，单独构建时 Maven 不会自动先构建它们。
- **做法**：加 `-am`（also make）：`mvn -o -B -ntp -pl co-qa/co-qa-application -am test`。

## 4. `class file version 65.0` 但 JDK 只到 61.0

- **现象**：Surefire 报 `has been compiled by a more recent version of the Java Runtime (class file version 65.0), this version only recognizes up to 61.0`。
- **根因**：机器上同时有 JDK 17 与 JDK 21，`JAVA_HOME` 指向 17。
- **做法**：`JAVA_HOME` 指向 JDK 21，并把 `%JAVA_HOME%\\bin` 放到 `PATH` 最前。

## 5. 传给 Maven 的 `-D` 参数被 PowerShell 拆开

- **现象**：`mvn test -Dtest=ArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false` 报 `Unknown lifecycle phase '.failIfNoSpecifiedTests=false'`。
- **根因**：PowerShell 把 `-Dsurefire.failIfNoSpecifiedTests=false` 拆成两半。
- **做法**：每个 `-D` 参数单独加引号：`'-Dtest=ArchitectureTest' '-Dsurefire.failIfNoSpecifiedTests=false'`。

## 6. `vite build` 报 `esbuild ... Access is denied`

- **现象**：前端构建在解包 esbuild 时失败，报 `remove ...\\Temp\\esbuild-xxx: Access is denied`。
- **根因**：esbuild 在 `%TEMP%` 下解包并清理临时目录，某些安全策略下该目录权限受限。
- **做法**：把 `TEMP`/`TMP` 指到仓库内的 `target/ci-local/tmp`（`ci-local.ps1` 已经这么做）。

## 7. Inno Setup 安装包报 `Error 5: 拒绝访问`（`%TEMP%\\is-xxx.tmp`）

- **现象**：装某个应用时报 `Setup was unable to create the directory "%TEMP%\\is-xxxx.tmp" — Error 5`，
  但手工在 `%TEMP%` 里建文件却是成功的。
- **根因**：安装器提权后的进程与沙箱临时目录的 ACL 不一致，与磁盘空间、普通读写权限无关。
- **做法**：优先找官方提供的**免安装版 / portable zip**，解压即用，完全不碰 `%TEMP%` 与注册表。

## 8. GitHub 大响应经管道读会被截断成半截 JSON

- **现象**：`JSON.parse` 报 `Expected ',' or '}' after property value in JSON at position ~370000`。
- **根因**：Windows 上把子进程 stdout 用管道抓取时，超大输出会在几百 KB 处被截断。
- **做法**：让 `curl` 用 `-o` 落到文件，再读文件解析，不要走 stdout。同时对 `/commits`、`/actions/runs` 这类大响应单独放宽超时。

## 9. `git fetch` 在隧道代理下直接崩掉 PowerShell 进程

- **现象**：`git ls-remote` 报 `SSL certificate ... unable to get local issuer certificate`；加了 `-c http.sslVerify=false` 后子进程以 `0xC0000409` 退出。
- **根因**：当前网络下 `github.com` 走本地隧道代理，schannel 与代理握手不稳定。
- **做法**：与远程仓库的读写改用 GitHub REST API（`--resolve api.github.com:443:<ip>`），
  本地 `git` 只用于查看历史；要同步工作副本时用 `同步本地仓库.cmd`（内部用 `--resolve` 直连）。

## 10. 端口版 Electron/Flutter 应用启动后窗口在托盘里

- **现象**：程序进程在，但 `MainWindowHandle = 0`，找不到窗口。
- **根因**：托盘类应用启动后主动隐藏主窗口，只留系统托盘图标。
- **做法**：用 `EnumWindows` 按 PID 枚举**包括隐藏窗口**（`IsWindowVisible = false` 也能拿到），
  再用托盘图标唤出；不要直接杀进程重启（会起第二个实例）。

## 11. `HTTP_PROXY` 指向已停掉的本地端口，`git clone` 报 `Failed to connect to 127.0.0.1:12450`

- **现象**：代理软件关掉之后，`git clone` / `git fetch` 报
  `fatal: unable to access '...': Failed to connect to 127.0.0.1 port 12450 after 2045 ms: Could not connect to server`；
  或者能连上但下载到一半断掉，报 `early EOF`、`error: 13387 bytes of body are still expected`
  `fetch-pack: unexpected disconnect while reading sideband packet`。
- **根因**：代理软件退出时没有清掉**用户级环境变量** `HTTP_PROXY` / `HTTPS_PROXY`（值仍是 `http://127.0.0.1:12450`）。
  `git` 读环境变量优先于自身配置，于是所有 HTTPS 请求都被送去一个没人监听的端口；
  半途断开的那些是隧道已被复位、但 `git` 还在读包体。
  用 `netsh winhttp show proxy` 查是 `Direct access` 也别急着排除——那是 WinHTTP 的配置，和 git 读的环境变量是两套。
- **做法**：先确认端口确实没人监听，再按需二选一。

```powershell
# 1) 确认：看用户级变量与端口监听
[Environment]::GetEnvironmentVariable('HTTP_PROXY','User')
Test-NetConnection 127.0.0.1 -Port 12450 -InformationLevel Quiet   # False = 没人监听

# 2) 永久修：清掉失效变量（重开终端生效）
[Environment]::SetEnvironmentVariable('HTTP_PROXY',  $null, 'User')
[Environment]::SetEnvironmentVariable('HTTPS_PROXY', $null, 'User')
[Environment]::SetEnvironmentVariable('ALL_PROXY',   $null, 'User')

# 3) 临时绕过：只对这一次命令生效，不动系统设置
$env:HTTP_PROXY=''; $env:HTTPS_PROXY=''
git -c http.proxy= -c https.proxy= clone <url>
```

  注意 `-c http.proxy=` 后面**必须留空值**才表示「不用代理」；写 `-c http.proxy` 不带等号是语法错误。
  另外网络本身抖动时，`--depth 1` + `--filter=blob:none` 的浅克隆比全量克隆更容易一次成功。

## 12. Steam++ / 加速器把 `github.com` 写进 hosts 指向 `127.0.0.1`，所有 GitHub 访问直接失败

- **现象**：`api.github.com` 报 `无法连接到远程服务器`；`curl` 返回 `http=000`、`exit=7`（连不上）；
  `Resolve-DnsName api.github.com` 解析结果是 **`127.0.0.1`**——公网域名解析到自己头上。
  `Test-NetConnection 20.205.243.168 -Port 443` 却是 `True`，说明**网络是通的，是解析被劫持**。
  更迷惑的是 `Test-NetConnection api.github.com -Port 443` 也返回 `False`，看起来像断网。
- **根因**：Steam++（Watt Toolkit）之类的加速器在「网络加速」开启时会往
  `%SystemRoot%\System32\drivers\etc\hosts` 里写一大段托管条目，形如：

  ```text
  # Steam++ Start
  127.0.0.1 api.github.com
  127.0.0.1 github.com
  127.0.0.1 raw.githubusercontent.com
  ...（还能有 huggingface.co / greasyfork.org / steampowered.com）
  # Steam++ End
  ```

  它原本是靠加速器自己的本地代理接住 443 再转发，但加速器一关（或它的代理没起来），
  这些域名就变成「指向本机 127.0.0.1 但没人监听 443」——连接被拒绝。
  **这段注释块就是标记**，`# Steam++ Start` 到 `# Steam++ End` 之间全是它写的。
- **先确认再动手**，三步分清「网络断」和「解析被劫」：

```powershell
# 1) 是不是被解析到自己头上了？
Resolve-DnsName api.github.com -Type A | Select-Object Name,IPAddress
#    出现 127.0.0.1 就是被劫持了

# 2) 用公共 DNS 拿真实 IP
Resolve-DnsName api.github.com -Server 223.5.5.5 -Type A | Select-Object IPAddress
#    本机实测为 20.205.243.168

# 3) 直连真实 IP 验证网络本身通不通
Test-NetConnection 20.205.243.168 -Port 443 -InformationLevel Quiet   # True = 网络没问题
```

- **做法**：三种，按「是否要继续用加速器」选。

  **A. 要留着加速器**：在 Steam++ 界面里关掉「网络加速」或把 GitHub 从加速列表移除，
  它退出时会自己清掉 hosts 段。

  **B. 不要加速器了**：手工删掉 `# Steam++ Start` 到 `# Steam++ End` 整段（含两行标记）。

  **C. 只是临时要跑一次命令**：不改 hosts，用 `--resolve` 绕过解析。

  ```powershell
  # B：删段（需要写 hosts 的权限；先备份）
  $hosts = "$env:SystemRoot\System32\drivers\etc\hosts"
  Copy-Item $hosts "$hosts.bak" -Force
  $lines = Get-Content $hosts; $out = @(); $skip = $false
  foreach ($l in $lines) {
    if ($l -match '^#\s*Steam\+\+\s*Start') { $skip = $true;  continue }
    if ($l -match '^#\s*Steam\+\+\s*End')   { $skip = $false; continue }
    if (-not $skip) { $out += $l }
  }
  [IO.File]::WriteAllLines($hosts, $out, (New-Object Text.UTF8Encoding($false)))
  # 立刻生效，不需要重启（浏览器有 DNS 缓存的话清一下）

  # C：不改任何系统设置，只对这一条命令生效
  $env:HTTP_PROXY=''; $env:HTTPS_PROXY=''; $env:NO_PROXY='*'
  curl.exe --resolve api.github.com:443:20.205.243.168 `
           -H "Authorization: Bearer $TOKEN" `
           "https://api.github.com/user"
  ```

  **关键坑：只清代理变量不管用。** 本次实测中，`$env:HTTP_PROXY` 清空后 `curl` 仍然 `exit=7`，
  因为拦路的是 **DNS 劫持**，不是代理。反过来，只删 hosts 但留着失效的 `HTTP_PROXY`
  也不行——`curl` 会先把请求送去 `127.0.0.1:12450`。**两处都要处理**：

  ```powershell
  # 一次清干净，然后验证
  $env:HTTP_PROXY=''; $env:HTTPS_PROXY=''; $env:ALL_PROXY=''
  $env:http_proxy=''; $env:https_proxy=''; $env:NO_PROXY='*'
  curl.exe -s -o NUL -w "%{http_code}" --resolve api.github.com:443:20.205.243.168 `
           --max-time 20 "https://api.github.com/rate_limit"   # 期望 200
  ```

- **顺带一提**：`Invoke-RestMethod` 在这个状态下会**卡住不返回**（不是立刻报错），
  因为它会一直重试。所以排查 GitHub 连通性时优先用 `curl.exe`，它超时就会明确退出（`exit=7` 连接失败、
  `exit=28` 超时），比等 PowerShell 卡死快得多。



