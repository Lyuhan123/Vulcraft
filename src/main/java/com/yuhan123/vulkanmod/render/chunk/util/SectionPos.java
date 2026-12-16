package com.yuhan123.vulkanmod.render.chunk.util;

import org.joml.Vector3i;

public final class SectionPos extends Vector3i {
   public SectionPos(int x, int y, int z) {
      super(x, y, z);
   }

   public int minX() {
      return this.x() * 16;
   }

   public int minY() {
      return this.y() * 16;
   }

   public int minZ() {
      return this.z() * 16;
   }

   public int maxX() {
      return this.minX() + 15;
   }

   public int maxY() {
      return this.minY() + 15;
   }

   public int maxZ() {
      return this.minZ() + 15;
   }
}
