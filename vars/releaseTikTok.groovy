import org.july.release.ReleaseStorage
/** 抖音工具登录态按机器共享；跨项目也必须串行执行登录与对应命令。 */
def withSession(Map c, Closure work) {
    def lease = ReleaseStorage.acquire(new File(c.farmRoot,'ToolSessions/TikTok'), env.BUILD_URL ?: env.BUILD_TAG)
    try {
        releaseJenkinsSecrets.withPair('douyin','DY_EMAIL','DY_PASSWORD') {
            releaseFiles.runDiagnosedBat('抖音登录','tmg login-e "%DY_EMAIL%" "%DY_PASSWORD%"',
                [env.DY_EMAIL, env.DY_PASSWORD])
            work()
        }
    } finally { ReleaseStorage.release(lease) }
}
def upload(Map c, Closure start = {}) {
    withSession(c) {
        start()
        releaseFiles.runCheckedBat('抖音正式包上传',
            'tmg upload "'+c.packageDir+'" -v "'+c.version+'" -c "'+c.description+'"',['Upload success'])
    }
}
def preview(Map c) {
    withSession(c) {
        releaseFiles.runCheckedBat('抖音采集码刷新',
            'tmg preview "'+c.collection+'" --disable-cache -o "'+c.qrcode+'"')
    }
}
def finalizePackage(Map c) {
    releaseFiles.mirrorManagedDirectory(c.raw,c.release,'release',c.sources)
    withSession(c) {
        def output = releaseFiles.runCheckedBat('抖音正式分包',
            'tt-wasmsplit-ci dosplit -p "'+c.release+'" -i '+c.ttAppId)
        releaseSplitMetrics.extractTikTokSplitVersion(output)
    }
}

def prepare(Map c, Closure start = {}) {
    def symbol = ReleaseStorage.tikTokSymbolPath(new File(c.raw).parentFile.parentFile, c.raw, c.symbolSha256 as String)
    withSession(c) {
        // 登录与平台操作之间持续持锁；本地准备完成后才记录 STARTED。
        releaseFiles.mirrorManagedDirectory(c.raw, c.collection, 'collection', c.sources)
        def refVersion = releaseSplitMetrics.readReference("${c.refRoot}\\last_split_version")
        echo "[CodeSplit] 抖音增量分包参考版本: ${refVersion ?: '未使用'}"
        def initCmd = "tt-wasmsplit-ci init -p \"${c.collection}\" -i ${c.ttAppId} -m \"v${c.version}#${c.sourceBuild}\""
        initCmd += ' -s "' + symbol + '"'
        if (refVersion) { initCmd += " -r ${refVersion}" }
        start()
        def output = releaseFiles.runCheckedBat('抖音 prepare 包生成', initCmd)
        if (!output.contains('开启分包成功') && !output.contains('当前小游戏包已开启分包，无需重复开启')) {
            error '[CodeSplit] 抖音 init 未确认开启分包，拒绝标记采集已启动'
        }
    }
}
