#!/usr/bin/env bash
# 导入图书封面：把封面图片放到 static/images/books/<SKU>/cover.jpg，并更新数据库 cover_image。
#
# 用法（三种来源都支持，可重复执行）：
#   1) 图片已是 <SKU>/cover.jpg 的目录树：./scripts/import-covers.sh <dir>
#   2) 扁平目录，图片名为 <SKU>.jpg / .png / .webp：./scripts/import-covers.sh <dir>
#   3) 只处理某一本：./scripts/import-covers.sh <dir> BK-001
#
# 本脚本只做「拷贝 + UPDATE cover_image」。没有图片的 SKU 会跳过，
# 页面自动回退到 CSS 绘制的书封（见 templates/fragments/layout.html 的 cover 片段）。
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC_DIR="${1:-}"
ONLY_SKU="${2:-}"
IMG_ROOT="$PROJECT_DIR/src/main/resources/static/images/books"

if [[ -z "$SRC_DIR" || ! -d "$SRC_DIR" ]]; then
  echo "用法: $0 <图片目录> [单个SKU]" >&2
  echo "  目录里放 <SKU>/cover.jpg，或扁平的 <SKU>.jpg|png|webp" >&2
  exit 1
fi

# 数据库连接从 application-dev.yaml 读取，密码不写进脚本
DB_URL=$(sed -n 's/^ *url: *//p' "$PROJECT_DIR/src/main/resources/application-dev.yaml" | head -1)
DB_USER=$(sed -n 's/^ *username: *//p' "$PROJECT_DIR/src/main/resources/application-dev.yaml" | head -1)
DB_PASS=$(sed -n 's/^ *password: *//p' "$PROJECT_DIR/src/main/resources/application-dev.yaml" | head -1)
DB_NAME=$(echo "$DB_URL" | sed -n 's#.*/\([^?]*\).*#\1#p')
DB_HOST=$(echo "$DB_URL" | sed -n 's#.*//\([^:]*\):.*#\1#p')
DB_PORT=$(echo "$DB_URL" | sed -n 's#.*//[^:]*:\([0-9]*\).*#\1#p')

echo "目标库: $DB_NAME@$DB_HOST:$DB_PORT"

# 收集待处理的 SKU：优先扁平文件名，其次子目录名
if [[ -n "$ONLY_SKU" ]]; then
  SKUS="$ONLY_SKU"
else
  SKUS=$( { ls "$SRC_DIR" 2>/dev/null | sed -n 's/\.\(jpg\|jpeg\|png\|webp\)$//p'
            ls -d "$SRC_DIR"/*/ 2>/dev/null | xargs -n1 basename; } | sort -u )
fi

imported=0; skipped=0

for sku in $SKUS; do
  src_file=""
  # 形式一：<SKU>/cover.*
  for ext in jpg jpeg png webp; do
    [[ -f "$SRC_DIR/$sku/cover.$ext" ]] && { src_file="$SRC_DIR/$sku/cover.$ext"; break; }
  done
  # 形式二：扁平 <SKU>.*
  if [[ -z "$src_file" ]]; then
    for ext in jpg jpeg png webp; do
      [[ -f "$SRC_DIR/$sku.$ext" ]] && { src_file="$SRC_DIR/$sku.$ext"; break; }
    done
  fi

  if [[ -z "$src_file" ]]; then
    echo "  跳过 $sku：找不到 $sku/cover.jpg 或 $sku.jpg|png|webp"
    skipped=$((skipped+1)); continue
  fi

  mkdir -p "$IMG_ROOT/$sku"
  # 源文件已经是目标文件时跳过拷贝（重复执行不会因为 cp 报错而中断）
  src_abs="$(cd "$(dirname "$src_file")" && pwd)/$(basename "$src_file")"
  dst_abs="$IMG_ROOT/$sku/cover.jpg"
  if [[ "$src_abs" != "$dst_abs" ]]; then
    cp "$src_file" "$dst_abs"
  fi
  mysql -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" -D "$DB_NAME" \
        -e "update product set cover_image='images/books/$sku/cover.jpg' where sku='$sku';" 2>/dev/null
  echo "  已导入 $sku  <-  ${src_file#$SRC_DIR/}"
  imported=$((imported+1))
done

echo "完成：导入 $imported 本，跳过 $skipped 本"
echo "图片目录：$IMG_ROOT"
