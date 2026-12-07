package com.qtools.originos;
import android.os.ParcelFileDescriptor;
interface IPackageService {
 String inventory(int user) = 0;
 String inspect(String pkg, int user) = 1;
 String change(String pkg, int user, String action, String acknowledgedRisk) = 2;
 String apkParts(String pkg, int user) = 3;
 String copyApk(String pkg, int user, int part, in ParcelFileDescriptor output) = 4;
 String loadDatabase(in ParcelFileDescriptor source, String revision) = 5;
 void destroy() = 16777114;
}
