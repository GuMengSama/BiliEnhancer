package io.github.bilipure.app

import io.github.bilipure.core.Category
import io.github.bilipure.core.Features
import io.github.bilipure.core.PointReport

data class PointGroup(val category: Category?, val points: List<PointReport>)

fun groupPoints(points: List<PointReport>): List<PointGroup> =
    points.groupBy { point -> Features.using(point.id).minOfOrNull { it.category } }
        .map { (category, grouped) -> PointGroup(category, grouped) }
        .sortedBy { it.category?.ordinal ?: Category.entries.size }
