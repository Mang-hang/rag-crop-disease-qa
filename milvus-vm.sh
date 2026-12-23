#!/usr/bin/env bash
# =====================================================================
# 在 Rocky9 虚拟机里启动 Milvus + Attu（给「农作物病虫害诊断系统」RAG 用）
#
# 用法（在虚拟机里，root 或有 docker 权限的用户）：
#   bash milvus-vm.sh start     启动 Milvus + Attu
#   bash milvus-vm.sh status    看状态和健康检查
#   bash milvus-vm.sh stop      停止并删除容器（数据卷保留）
#   bash milvus-vm.sh reset     停止并删除容器 + 删除数据卷（彻底重来）
#   bash milvus-vm.sh logs      看 Milvus 最近 60 行日志
#
# 重要：不要用 standalone_embed.sh！
#   那个脚本会解压 squashfs 压缩包，在 VirtualBox + Rocky9 5.14 内核上
#   单核/小内存时必然触发 mksquashfs soft lockup，虚拟机直接卡死。
#   本脚本用官方 milvus 镜像的普通 tar 层，不走 squashfs。
#
# 另一个关键点：直接用 `docker run milvus run standalone` 是起不来的。
#   Milvus standalone 默认要连 etcd（元数据）和 MinIO（对象存储），
#   没有这两个容器会报 "failed to connect to etcd" 然后退出。
#   这里用 Milvus 2.4+ 自带的能力，一个容器搞定：
#     ETCD_USE_EMBED=true        进程内嵌入式 etcd
#     COMMON_STORAGETYPE=local   数据写本地磁盘，不用 MinIO
# =====================================================================
set -euo pipefail

MILVUS_IMAGE="${MILVUS_IMAGE:-milvusdb/milvus:v2.5.5}"
ATTU_IMAGE="${ATTU_IMAGE:-zilliz/attu:v2.4}"
MILVUS_NAME="${MILVUS_NAME:-milvus}"
ATTU_NAME="${ATTU_NAME:-attu}"
VOLUME_NAME="${VOLUME_NAME:-milvus-data}"

need_docker() {
    if ! command -v docker >/dev/null 2>&1; then
        echo "找不到 docker 命令，先装/启动 Docker 再来" >&2
        exit 1
    fi
    if ! docker info >/dev/null 2>&1; then
        echo "docker 守护进程没起来，先执行: systemctl start docker" >&2
        exit 1
    fi
}

open_ports() {
    # firewalld 存在才放行，不存在（或没开）就跳过，不报错
    if command -v firewall-cmd >/dev/null 2>&1 && firewall-cmd --state >/dev/null 2>&1; then
        echo "==> 放行防火墙端口 19530 / 9091 / 3000"
        firewall-cmd --add-port=19530/tcp --permanent >/dev/null
        firewall-cmd --add-port=9091/tcp  --permanent >/dev/null
        firewall-cmd --add-port=3000/tcp  --permanent >/dev/null
        firewall-cmd --reload >/dev/null
    else
        echo "==> firewalld 未运行，跳过端口放行"
    fi
}

wait_healthy() {
    echo "==> 等 Milvus 就绪（最多 180 秒）"
    for i in $(seq 1 60); do
        if curl -sf http://127.0.0.1:9091/healthz >/dev/null 2>&1; then
            echo "    Milvus 已就绪（第 $((i * 3)) 秒）"
            return 0
        fi
        # 容器已经退出了就别傻等
        if [ "$(docker inspect -f '{{.State.Running}}' "$MILVUS_NAME" 2>/dev/null)" != "true" ]; then
            echo "    Milvus 容器已退出，下面是日志：" >&2
            docker logs --tail 40 "$MILVUS_NAME" >&2 || true
            return 1
        fi
        sleep 3
    done
    echo "    180 秒还没就绪，看日志：bash $0 logs" >&2
    return 1
}

cmd_start() {
    need_docker

    # 旧容器先清掉，避免 name 冲突
    docker rm -f "$MILVUS_NAME" >/dev/null 2>&1 || true
    docker rm -f "$ATTU_NAME"   >/dev/null 2>&1 || true

    open_ports

    echo "==> 启动 Milvus（$MILVUS_IMAGE）"
    docker run -d --name "$MILVUS_NAME" \
        --network host \
        -e ETCD_USE_EMBED=true \
        -e ETCD_DATA_DIR=/var/lib/milvus/etcd \
        -e COMMON_STORAGETYPE=local \
        -e LOCALSTORAGE_PATH=/var/lib/milvus/data \
        -e DEPLOY_MODE=STANDALONE \
        -v "$VOLUME_NAME":/var/lib/milvus \
        --restart unless-stopped \
        "$MILVUS_IMAGE" \
        milvus run standalone

    wait_healthy

    echo "==> 启动 Attu（$ATTU_IMAGE）"
    docker run -d --name "$ATTU_NAME" \
        --network host \
        -e MILVUS_URL=127.0.0.1:19530 \
        --restart unless-stopped \
        "$ATTU_IMAGE" >/dev/null

    echo
    echo "启动完成："
    ip -4 addr show scope global | awk '/inet /{print "    本机 IP: " $2}' | cut -d/ -f1
    echo "    Attu 网页 : http://<上面这个IP>:3000"
    echo "    连接地址  : <上面这个IP>:19530 （账号密码留空）"
    echo
    echo "Windows 侧启动后端："
    echo "    \$env:MILVUS_HOST = \"<上面这个IP>\""
    echo "    java -jar target\\nongshitong-1.0-SNAPSHOT.jar --spring.profiles.active=milvus"
}

cmd_status() {
    need_docker
    echo "==> 容器"
    docker ps -a --filter "name=^/${MILVUS_NAME}$" --filter "name=^/${ATTU_NAME}$" \
        --format "table {{.Names}}\t{{.Status}}\t{{.Ports}}"
    echo
    echo "==> Milvus 健康检查（9091/healthz）"
    if curl -sf http://127.0.0.1:9091/healthz; then
        echo "  <- OK"
    else
        echo "  未通过（不是 HTTP 端口的问题，9091 就是健康检查口）"
    fi
    echo
    echo "==> 监听端口"
    ss -lntp 2>/dev/null | grep -E ':(19530|9091|3000)\s' || echo "  没看到 19530/9091/3000 在监听"
    echo
    echo "提示：curl 127.0.0.1:19530 返回 Empty reply from server 是正常的，那是 gRPC 口。"
}

cmd_stop() {
    need_docker
    echo "==> 停止并删除容器（数据卷 $VOLUME_NAME 保留）"
    docker rm -f "$ATTU_NAME"   >/dev/null 2>&1 || true
    docker rm -f "$MILVUS_NAME" >/dev/null 2>&1 || true
    echo "完成。想彻底清空数据用：bash $0 reset"
}

cmd_reset() {
    need_docker
    cmd_stop
    echo "==> 删除数据卷 $VOLUME_NAME"
    docker volume rm "$VOLUME_NAME" >/dev/null 2>&1 || true
    echo "完成，下次 start 会从零开始。"
}

cmd_logs() {
    need_docker
    docker logs --tail 60 "$MILVUS_NAME" 2>&1 || true
}

case "${1:-start}" in
    start)  cmd_start  ;;
    status) cmd_status ;;
    stop)   cmd_stop   ;;
    reset)  cmd_reset  ;;
    logs)   cmd_logs   ;;
    *)
        echo "未知参数：$1"
        echo "用法：bash $0 {start|status|stop|reset|logs}"
        exit 1
        ;;
esac
