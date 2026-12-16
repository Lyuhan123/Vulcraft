package com.yuhan123.vulkanmod.render.chunk.build.task;

import com.google.common.collect.Lists;
import net.minecraft.tileentity.TileEntity;
import com.yuhan123.vulkanmod.render.vertex.QuadSorter;

import org.jetbrains.annotations.Nullable;
import java.util.List;

public class CompiledSection {
    public static final CompiledSection UNCOMPILED = new CompiledSection();

    boolean isCompletelyEmpty = false;
    final List<TileEntity> blockEntities = Lists.newArrayList();
    @Nullable QuadSorter.SortState transparencyState;

    public boolean hasTransparencyState() {
        return this.transparencyState != null;
    }

    public List<TileEntity> getBlockEntities() {
        return this.blockEntities;
    }
}


