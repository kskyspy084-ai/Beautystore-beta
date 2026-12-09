package com.beautystore.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beautystore.app.data.Category
import com.beautystore.app.i18n.tr

/** Cây danh mục: nhóm lớn (parentId rỗng) -> danh mục con. Sản phẩm chưa có danh mục thuộc nhóm "Sản phẩm khác". */
class CatTree(categories: List<Category>) {
    private val sorter = compareBy<Category>({ it.sortOrder }, { it.name.lowercase() })
    val groups: List<Category> = categories.filter { it.parentId == null }.sortedWith(sorter)
    val children: Map<Long, List<Category>> = categories.filter { it.parentId != null }.groupBy { it.parentId!! }.mapValues { it.value.sortedWith(sorter) }
    val byId: Map<Long, Category> = categories.associateBy { it.id }
    /** Nhóm "Sản phẩm khác" có thật trên máy chủ, hoặc nhóm ảo */
    val otherId: Long = groups.firstOrNull { it.name == OTHER_NAME }?.id ?: OTHER

    fun groupOf(categoryId: Long?): Long = categoryId?.let { byId[it] }?.let { it.parentId ?: it.id } ?: otherId

    /** "Trang điểm › Môi" */
    fun path(categoryId: Long?): String {
        val c = categoryId?.let { byId[it] } ?: return tr(OTHER_NAME)
        val g = c.parentId?.let { byId[it] }
        return if (g != null) "${tr(g.name)} › ${tr(c.name)}" else tr(c.name)
    }

    fun matches(group: Long?, child: Long?, categoryId: Long?): Boolean =
        group == null || (groupOf(categoryId) == group && (child == null || child == categoryId))

    /** Danh mục gán được cho sản phẩm: danh mục con, hoặc chính nhóm nếu nhóm không có danh mục con */
    fun selectable(): List<Category> = groups.flatMap { g -> children[g.id]?.takeIf { it.isNotEmpty() } ?: listOf(g) }

    companion object {
        const val OTHER = -1L
        const val OTHER_NAME = "Sản phẩm khác"
    }
}

/** Lọc theo cây danh mục: hàng nhóm lớn (biểu tượng + số sản phẩm), bấm nhóm thì hiện hàng danh mục con */
@Composable
fun CategoryTreeChips(
    tree: CatTree,
    categoryIds: List<Long?>,
    group: Long?,
    child: Long?,
    onChange: (Long?, Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    val groupCount = remember(tree, categoryIds) { categoryIds.groupingBy { tree.groupOf(it) }.eachCount() }
    val childCount = remember(categoryIds) { categoryIds.filterNotNull().groupingBy { it }.eachCount() }
    val groups = remember(tree, groupCount) {
        tree.groups.filter { (groupCount[it.id] ?: 0) > 0 } +
            (if (tree.otherId == CatTree.OTHER && (groupCount[CatTree.OTHER] ?: 0) > 0)
                listOf(Category(id = CatTree.OTHER, name = CatTree.OTHER_NAME, icon = "📦")) else emptyList())
    }
    val kids = group?.let { tree.children[it] }?.filter { (childCount[it.id] ?: 0) > 0 } ?: emptyList()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { CountChip(tr("Tất cả"), "", categoryIds.size, group == null) { onChange(null, null) } }
            items(groups, key = { it.id }) { g -> CountChip(tr(g.name), g.icon, groupCount[g.id] ?: 0, group == g.id) { onChange(g.id, null) } }
        }
        AnimatedVisibility(kids.size > 1) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { CountChip(tr("Tất cả"), "", null, child == null, small = true) { onChange(group, null) } }
                items(kids, key = { it.id }) { k -> CountChip(tr(k.name), "", childCount[k.id] ?: 0, child == k.id, small = true) { onChange(group, k.id) } }
            }
        }
    }
}

@Composable
private fun CountChip(label: String, icon: String, count: Int?, selected: Boolean, small: Boolean = false, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (icon.isNotBlank()) Text(icon, fontSize = if (small) 12.sp else 15.sp)
                Text(label, fontSize = if (small) 12.sp else 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                if (count != null) Text("$count", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        modifier = if (small) Modifier.height(30.dp) else Modifier
    )
}
