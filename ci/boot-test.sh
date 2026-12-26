#!/usr/bin/env bash
# CI 開服測試：用真的 Folia 開一次服，看 DynamicShop 抓不抓得到晚註冊的 Vault 經濟。
# 用法：ci/boot-test.sh <情境名稱> <DynamicShop jar> <經濟註冊延遲 tick（0＝跟著插件啟用）>
# 需要：$WORK/folia.jar、$WORK/vault.jar、$WORK/LateEconomy.jar（由 workflow 先下載／編譯好）。
# 只寫紀錄，不判斷成敗；判斷在 workflow 的下一步。
set -u
name="$1"; ds_jar="$2"; delay="$3"
dir="$WORK/run-$name"
rm -rf "$dir"; mkdir -p "$dir/plugins"
cp "$WORK/folia.jar" "$dir/"
cp "$WORK/vault.jar" "$WORK/LateEconomy.jar" "$dir/plugins/"
cp "$ds_jar" "$dir/plugins/DynamicShop.jar"
cd "$dir"
# 測試用的一次性伺服器：同意 Minecraft EULA、離線模式、平地，開完就刪
echo "eula=true" > eula.txt
cat > server.properties <<PROPS
online-mode=false
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
view-distance=2
simulation-distance=2
server-port=25599
PROPS
mkfifo in.fifo
( sleep 600 > in.fifo ) &   # 讓 stdin 一直開著
holder=$!
LATE_ECONOMY_DELAY_TICKS="$delay" timeout 300 java -Xms1G -Xmx2G -jar folia.jar --nogui < in.fifo > server.log 2>&1 &
pid=$!
# 等開服完成
for i in $(seq 1 240); do
  grep -q 'Done (' server.log && break
  kill -0 $pid 2>/dev/null || break
  sleep 1
done
# 再等 20 秒：涵蓋舊版 3 次 × 2 秒的重試和 LateEconomy 的延遲註冊（200 tick = 10 秒）
sleep 20
echo "dsdebug" > in.fifo || true
sleep 3
echo "stop" > in.fifo || true
for i in $(seq 1 60); do kill -0 $pid 2>/dev/null || break; sleep 1; done
kill $pid 2>/dev/null || true
kill $holder 2>/dev/null || true
echo "===== $name（延遲 $delay tick）相關紀錄 ====="
grep -E 'DShop|DynamicShop|LateEconomy|CI-CHECK|Vault|ERROR|Exception' server.log | grep -v 'Unable to resolve' | head -80
exit 0
