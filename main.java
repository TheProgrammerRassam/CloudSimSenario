package org.cloudbus.cloudsim.examples; // اسم الحزمة (Package) التي يوجد فيها الملف داخل مشروع CloudSim
import java.io.FileWriter; // لكتابة النص داخل الملفات (CSV وملف الشبكة)
import java.io.PrintWriter; // لطباعة الأسطر داخل الملف بسهولة (println)
import java.util.*; // مكتبات جافا العامة: List و Map و Random و Calendar وغيرها

import org.cloudbus.cloudsim.*; // الأصناف الأساسية في CloudSim: Host و Vm و Cloudlet و Datacenter ...
import org.cloudbus.cloudsim.core.CloudSim; // محرك المحاكاة الرئيسي (تشغيل وإيقاف المحاكاة)
import org.cloudbus.cloudsim.provisioners.BwProvisionerSimple; // موزّع عرض النطاق (Bandwidth) على الـ VMs
import org.cloudbus.cloudsim.provisioners.PeProvisionerSimple; // موزّع قدرة المعالج (MIPS) على الـ VMs
import org.cloudbus.cloudsim.provisioners.RamProvisionerSimple; // موزّع الذاكرة (RAM) على الـ VMs

/**
 *
 * الشركة   : SpeedyShop (متجر إلكتروني)
 * الفرق    : 3 فرق -> فريق الويب (تصفح المنتجات)، فريق الطلبات (السلة وقاعدة البيانات)، فريق الدفع
 * الخدمات  : واجهة الويب، معالجة الطلبات، معالجة الدفع
 *
 * شبكة الشركة (9 عقد و 8 وصلات) -- انظر المصفوفتين NODES و EDGES بالأسفل.
 * تحسين الأداء : توزيع الـ VMs (FirstFit / BestFit / WorstFit)
 *                جدولة الـ Cloudlets (TimeShared / SpaceShared)
 *                المقاييس: زمن التنفيذ، زمن الانتظار، استخدام المعالج
 * التكاليف : تكلفة الذاكرة / التخزين / الـ Bandwidth / الثانية
 * المخرجات : results.csv (لكل Cloudlet) + scenario_summary.csv (مقارنة السيناريوهات)
 *
 * التشغيل: javac -cp "cloudsim-3.0.3.jar" OnlineStoreSimulation.java
 *          java  -cp ".;cloudsim-3.0.3.jar" OnlineStoreSimulation
 */

public class OnlineStoreSimulation { // الصنف الرئيسي للمشروع

    // ---------------- نموذج التكاليف (معادلات CloudSim) ----------------
    static final double COST_PER_SEC = 3.0;       // تكلفة كل ثانية معالجة (CPU)
    static final double COST_PER_MEM = 0.05;      // تكلفة كل 1 MB من الذاكرة RAM
    static final double COST_PER_STORAGE = 0.001; // تكلفة كل 1 MB من التخزين
    static final double COST_PER_BW = 0.01;       // تكلفة كل وحدة Bandwidth أو نقل بيانات

    // ---------------- تصميم الشبكة (Topology) ----------------
    static final String TOPOLOGY_FILE = "topology.brite"; // اسم ملف الشبكة الذي سيُنشأ ويقرؤه CloudSim
    static final String[] NODES = { // أسماء العقد التسع: الرقم ثم الاسم
        "0:Users-Router", "1:Core-Router", "2:Core-Switch", "3:Web-Switch",
        "4:DB-Switch", "5:Web-Server", "6:App-Server", "7:DB-Server", "8:Payment-Server"
    };
    // كل سطر وصلة: رقم الوصلة، من عقدة، إلى عقدة، التأخير Delay (بالثواني)، السرعة BW (Mbps)
    static final double[][] EDGES = {
        {0, 0, 1, 0.0050, 1000},   // وصلة 0: من الراوتر 0 إلى الراوتر 1، تأخير 5 ms، سرعة 1000
        {1, 1, 2, 0.0010, 10000},  // وصلة 1: من الراوتر 1 إلى السويتش 2، تأخير 1 ms، سرعة 10000
        {2, 2, 3, 0.0005, 10000},  // وصلة 2: من السويتش 2 إلى سويتش الويب 3
        {3, 2, 4, 0.0005, 10000},  // وصلة 3: من السويتش 2 إلى سويتش قاعدة البيانات 4
        {4, 3, 5, 0.0002, 1000},   // وصلة 4: من سويتش الويب إلى خادم الويب 5
        {5, 3, 6, 0.0002, 1000},   // وصلة 5: من سويتش الويب إلى خادم التطبيق 6
        {6, 4, 7, 0.0002, 1000},   // وصلة 6: من سويتش قاعدة البيانات إلى خادم قاعدة البيانات 7
        {7, 4, 8, 0.0002, 1000}    // وصلة 7: من سويتش قاعدة البيانات إلى خادم الدفع 8
    };
    static final int BROKER_NODE = 0;     // المستخدمون (الـ Broker) يدخلون من العقدة 0 (الراوتر)
    static final int DATACENTER_NODE = 2; // مركز البيانات (Datacenter) متصل بالعقدة 2 (السويتش الرئيسي)
    static final String[] TEAMS = {"Web", "Orders", "Payments"}; // أسماء الفرق الثلاثة
    static final int NUM_CLOUDLETS = 30; // عدد الطلبات (Cloudlets) في كل سيناريو
    enum Mode { FIRST_FIT, BEST_FIT, WORST_FIT } // أنواع سياسات توزيع الـ VMs على الـ Hosts

    // ---------------- إعدادات الـ VMs ----------------

    static class VmConfig { // صنف صغير يحفظ مواصفات نوع من الـ VMs
        String name;
        int count;
        double mips;
        int pes;
        int ram;
        long bw;
        long size; // الاسم، العدد، السرعة، المعالجات، الذاكرة، الشبكة، التخزين
        VmConfig(String n, int c, double m, int p, int r, long b, long s) { // دالة بناء تستقبل القيم
            name = n;
            count = c;
            mips = m;
            pes = p;
            ram = r;
            bw = b;
            size = s; // تخزين القيم داخل المتغيرات
        }
    }

    // ---------------- سياسة مخصصة لتوزيع الـ VMs على الـ Hosts ----------------

    static class CustomVmAllocationPolicy extends VmAllocationPolicy { // ترث من الصنف الأساسي في CloudSim
        private final Mode mode; // نوع السياسة المختارة (FirstFit أو BestFit أو WorstFit)
        private final Map<String, Host> vmTable = new HashMap<String, Host>(); // جدول يربط كل VM بالـ Host الموجودة عليه
        final Map<Integer, Integer> placement = new HashMap<Integer, Integer>(); // يحفظ رقم VM -> رقم Host (لكتابته في CSV)
        CustomVmAllocationPolicy(List<? extends Host> list, Mode mode) { // دالة البناء: قائمة الـ Hosts والسياسة
            super(list); // تمرير قائمة الـ Hosts للصنف الأب
            this.mode = mode; // حفظ نوع السياسة
        }
        @Override
        public boolean allocateHostForVm(Vm vm) { // اختيار Host مناسب للـ VM وإنشائها عليه
            if (vmTable.containsKey(vm.getUid())) return false; // إذا كانت الـ VM موضوعة مسبقاً لا نكررها
            Host chosen = null; // الـ Host التي سنختارها (لم نختر بعد)
            List<Host> hosts = getHostList(); // قائمة كل الـ Hosts في مركز البيانات
            for (Host h : hosts) { // نمر على الـ Hosts واحدة واحدة
                if (!h.isSuitableForVm(vm)) continue; // نتجاهل الـ Host التي لا تتسع للـ VM
                if (mode == Mode.FIRST_FIT) { chosen = h; break; } // FirstFit: نأخذ أول Host مناسبة ونتوقف
                if (chosen == null) { chosen = h; continue; } // أول Host مناسبة نجدها تصبح المرشحة الحالية
                double f = h.getVmScheduler().getAvailableMips(); // الـ MIPS المتاحة في الـ Host الحالية
                double c = chosen.getVmScheduler().getAvailableMips(); // الـ MIPS المتاحة في المرشحة السابقة
                if (mode == Mode.BEST_FIT && f < c) chosen = h;   // BestFit: نختار الأقل مساحة متاحة (الأضيق)
                if (mode == Mode.WORST_FIT && f > c) chosen = h;  // WorstFit: نختار الأكثر مساحة متاحة
            }
            return chosen != null && allocateHostForVm(vm, chosen); // إذا وُجدت Host ننشئ الـ VM عليها ونرجع النتيجة
        }
        @Override
        public boolean allocateHostForVm(Vm vm, Host host) { // إنشاء الـ VM على Host محددة
            if (host.vmCreate(vm)) { // محاولة إنشاء الـ VM على الـ Host
                vmTable.put(vm.getUid(), host); // تسجيل أن هذه الـ VM على هذه الـ Host
                placement.put(vm.getId(), host.getId()); // تسجيل الأرقام لاستخدامها في ملف CSV
                return true; // نجح الإنشاء
            }
            return false; // فشل الإنشاء (الـ Host لا تتسع)
        }
        @Override
        public List<Map<String, Object>> optimizeAllocation(List<? extends Vm> vmList) { // إعادة توزيع الـ VMs (غير مستخدمة هنا)
            return null; // لا نعيد توزيع شيء
        }
        @Override
        public void deallocateHostForVm(Vm vm) { // إزالة الـ VM من الـ Host عند انتهاء المحاكاة
            Host h = vmTable.remove(vm.getUid()); // حذف الـ VM من الجدول مع جلب الـ Host
            if (h != null) h.vmDestroy(vm); // إذا وُجدت الـ Host ندمّر الـ VM عليها
        }
        @Override
        public Host getHost(Vm vm) { // معرفة الـ Host التي تحمل VM معينة
            return vmTable.get(vm.getUid()); // البحث في الجدول
        }
        @Override
        public Host getHost(int vmId, int userId) { // نفس الدالة لكن بالأرقام بدل الكائن
            return vmTable.get(Vm.getUid(userId, vmId)); // نبني المعرف الفريد ثم نبحث
        }
    }

    // ---------------- نتيجة كل سيناريو ----------------

    static class ScenarioResult { // صنف يحفظ نتائج سيناريو واحد
        String name;
        String vmConfig;
        String cloudletSched;
        String vmPolicy; // اسم السيناريو، نوع الـ VM، الجدولة، سياسة التوزيع

        int vmCount;
        int success;
        int hostsUsed; // عدد الـ VMs، عدد الطلبات الناجحة، عدد الـ Hosts المستخدمة

        double avgExec;
        double avgWait;
        double makespan;
        double utilization; // متوسط التنفيذ، متوسط الانتظار، زمن الإنجاز الكلي، استخدام المعالج

        double cpuCost;
        double bwCost;
        double memCost;
        double storageCost;
        double totalCost; // تكلفة المعالج، الشبكة، الذاكرة، التخزين، المجموع
    }

    public static void main(String[] args) throws Exception { // نقطة بداية تشغيل البرنامج
        writeTopologyFile(); // إنشاء ملف الشبكة topology.brite
        VmConfig[] configs = { // إعدادان للـ VMs نقارن بينهما
            new VmConfig("A-8xSmall", 8, 1000, 1, 512, 1000, 10000),  // A: 8 آلات صغيرة (1000 MIPS و 512 MB)
            new VmConfig("B-4xLarge", 4, 2000, 1, 1024, 2000, 20000)  // B: 4 آلات كبيرة (2000 MIPS و 1024 MB)
        };
        PrintWriter detail = new PrintWriter(new FileWriter("results.csv")); // فتح ملف النتائج التفصيلية
        detail.println("Scenario,CloudletId,Team,VMId,HostId,StartTime,FinishTime,ExecutionTime,WaitingTime,Cost,Status"); // كتابة عناوين الأعمدة
        List<ScenarioResult> all = new ArrayList<ScenarioResult>(); // قائمة تجمع نتائج كل السيناريوهات
        for (VmConfig cfg : configs) { // حلقة على إعدادي الـ VMs
            for (boolean spaceShared : new boolean[]{false, true}) { // حلقة على الجدولة: false = TimeShared و true = SpaceShared
                for (Mode mode : Mode.values()) { // حلقة على سياسات التوزيع الثلاث
                    all.add(runScenario(cfg, spaceShared, mode, detail)); // تشغيل سيناريو وحفظ نتيجته (2×2×3 = 12 سيناريو)
                }
            }
        }
        detail.close(); // إغلاق ملف results.csv

        // ----- ملف الملخص وجدول الطباعة في الشاشة -----
        PrintWriter sum = new PrintWriter(new FileWriter("scenario_summary.csv")); // فتح ملف الملخص
        sum.println("Scenario,VMConfig,CloudletScheduler,VmPolicy,VMs,HostsUsed,Successful,AvgExecTime,AvgWaitTime,Makespan,CPUUtilization%,CPUCost,MemoryCost,StorageCost,BandwidthCost,TotalCost"); // عناوين أعمدة الملخص
        System.out.println(); // سطر فارغ في الشاشة
        System.out.println("==================== SUMMARY ===================="); // عنوان جدول النتائج
        System.out.printf("%-34s %6s %8s %8s %9s %7s %10s%n", // طباعة عناوين الجدول بتنسيق منظم
            "Scenario", "Hosts", "AvgExec", "AvgWait", "Makespan", "CPU%", "TotalCost");
        ScenarioResult cheapest = all.get(0);
        ScenarioResult fastest = all.get(0); // نبدأ بافتراض أن أول سيناريو هو الأرخص والأسرع
        for (ScenarioResult r : all) { // المرور على نتائج كل السيناريوهات
            sum.println(String.format(Locale.US, "%s,%s,%s,%s,%d,%d,%d,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f", // كتابة سطر في ملف الملخص
                r.name, r.vmConfig, r.cloudletSched, r.vmPolicy, r.vmCount, r.hostsUsed, r.success,
                r.avgExec, r.avgWait, r.makespan, r.utilization,
                r.cpuCost, r.memCost, r.storageCost, r.bwCost, r.totalCost));
            System.out.println(String.format(Locale.US, "%-34s %6d %8.2f %8.2f %9.2f %7.2f %10.2f", // طباعة نفس السطر في الشاشة
                r.name, r.hostsUsed, r.avgExec, r.avgWait, r.makespan, r.utilization, r.totalCost));
            if (r.totalCost < cheapest.totalCost) cheapest = r; // إذا كانت تكلفته أقل يصبح هو الأرخص
            if (r.makespan < fastest.makespan) fastest = r;     // إذا كان زمنه أقل يصبح هو الأسرع
        }
        sum.close(); // إغلاق ملف الملخص
        System.out.println(); // سطر فارغ
        System.out.println(String.format(Locale.US, "Cheapest scenario : %s (total cost = %.2f)", cheapest.name, cheapest.totalCost)); // طباعة أرخص سيناريو
        System.out.println(String.format(Locale.US, "Fastest scenario  : %s (makespan = %.2f s)", fastest.name, fastest.makespan)); // طباعة أسرع سيناريو

        // أرخص إعداد VM (أقل تكلفة كلية وصل إليها كل إعداد)
        Map<String, Double> best = new LinkedHashMap<String, Double>(); // يحفظ أقل تكلفة لكل إعداد
        for (ScenarioResult r : all) { // نمر على كل النتائج
            Double cur = best.get(r.vmConfig); // أقل تكلفة محفوظة حالياً لهذا الإعداد
            if (cur == null || r.totalCost < cur) best.put(r.vmConfig, r.totalCost); // نحدّثها إذا وجدنا تكلفة أقل
        }
        String cheapCfg = null;
        double cheapVal = Double.MAX_VALUE; // أرخص إعداد وقيمته (نبدأ بقيمة كبيرة جداً)
        for (Map.Entry<String, Double> e : best.entrySet()) { // نمر على الإعدادين
            System.out.println(String.format(Locale.US, "VM config %-10s best total cost = %.2f", e.getKey(), e.getValue())); // طباعة أفضل تكلفة لكل إعداد
            if (e.getValue() < cheapVal) { cheapVal = e.getValue(); cheapCfg = e.getKey(); } // حفظ الأرخص بينهما
        }
        System.out.println("Cheapest VM configuration: " + cheapCfg); // طباعة اسم أرخص إعداد VM
        System.out.println("Files written: results.csv, scenario_summary.csv, " + TOPOLOGY_FILE); // إعلام المستخدم بالملفات الناتجة
    }

    // ------------------------------------------------------------------
    // دالة تشغّل سيناريو كاملاً (محاكاة واحدة) وترجع نتائجه

    static ScenarioResult runScenario(VmConfig cfg, boolean spaceShared, Mode mode, PrintWriter detail) {
        String schedName = spaceShared ? "SpaceShared" : "TimeShared"; // اسم نوع الجدولة للطباعة
        String scenario = cfg.name + "|" + schedName + "|" + mode; // اسم السيناريو = الإعداد | الجدولة | السياسة
        Log.disable(); // إيقاف رسائل CloudSim الطويلة في الشاشة
        CloudSim.init(1, Calendar.getInstance(), false); // تهيئة المحاكاة: مستخدم واحد، بدون تتبع الأحداث
        NetworkTopology.buildNetworkTopology(TOPOLOGY_FILE); // قراءة ملف الشبكة وبناء التوبولوجي
        CustomVmAllocationPolicy[] policyHolder = new CustomVmAllocationPolicy[1]; // مصفوفة لتمرير السياسة خارج الدالة
        Datacenter dc = createDatacenter("SpeedyShop_DC", mode, policyHolder); // إنشاء مركز البيانات
        DatacenterBroker broker; // الوسيط الذي يمثل المستخدمين ويرسل الطلبات
        try {
            broker = new DatacenterBroker("Broker"); // إنشاء الـ Broker
        } catch (Exception e) {
            throw new RuntimeException(e); // إذا حدث خطأ نوقف البرنامج برسالة خطأ
        }

        // ربط كيانات CloudSim بعقد الشبكة
        NetworkTopology.mapNode(dc.getId(), DATACENTER_NODE); // ربط مركز البيانات بالعقدة 2
        NetworkTopology.mapNode(broker.getId(), BROKER_NODE); // ربط الـ Broker بالعقدة 0

        // إنشاء الـ VMs
        List<Vm> vmList = new ArrayList<Vm>(); // قائمة الـ VMs
        for (int i = 0; i < cfg.count; i++) { // حلقة بعدد الـ VMs المطلوب
            CloudletScheduler cs = spaceShared ? new CloudletSchedulerSpaceShared() : new CloudletSchedulerTimeShared(); // اختيار نوع جدولة الـ Cloudlets
            vmList.add(new Vm(i, broker.getId(), cfg.mips, cfg.pes, cfg.ram, cfg.bw, cfg.size, "Xen", cs)); // إنشاء VM بمواصفات الإعداد
        }
        broker.submitVmList(vmList); // إرسال قائمة الـ VMs للـ Broker ليطلب إنشاءها

        // إنشاء الـ Cloudlets: طلبات فرق الشركة الثلاثة (ثابتة ولا تتغير بين التشغيلات)
        Random rnd = new Random(42); // مولّد أرقام عشوائية ببذرة ثابتة 42 ليتكرر نفس الناتج
        List<Cloudlet> cloudletList = new ArrayList<Cloudlet>(); // قائمة الطلبات
        UtilizationModel full = new UtilizationModelFull(); // نموذج استخدام كامل (100%) للمعالج والذاكرة والشبكة
        long fileSize = 300, outputSize = 300; // حجم ملف الدخل وحجم الناتج لكل طلب
        double totalMI = 0; // مجموع أطوال كل الطلبات (بوحدة MI) لحساب الاستخدام لاحقاً
        for (int i = 0; i < NUM_CLOUDLETS; i++) { // حلقة لإنشاء 30 طلباً
            int team = i % 3; // تحديد الفريق: 0 ويب، 1 طلبات، 2 دفع (بالتناوب)
            long length; // طول الطلب بوحدة MI (مليون تعليمة)
            if (team == 0) length = 5000 + rnd.nextInt(10000);        // الويب: قصير (5000 إلى 14999)
            else if (team == 1) length = 20000 + rnd.nextInt(20000);  // الطلبات: متوسط (20000 إلى 39999)
            else length = 40000 + rnd.nextInt(30000);                 // الدفع: طويل (40000 إلى 69999)
            Cloudlet c = new Cloudlet(i, length, 1, fileSize, outputSize, full, full, full); // إنشاء الطلب (يستخدم معالجاً واحداً)
            c.setUserId(broker.getId()); // تحديد أن صاحب الطلب هو الـ Broker
            cloudletList.add(c); // إضافة الطلب للقائمة
            totalMI += length; // جمع الطول للمجموع الكلي
        }
        broker.submitCloudletList(cloudletList); // إرسال الطلبات للـ Broker
        for (int i = 0; i < cloudletList.size(); i++) { // توزيع الطلبات على الـ VMs
            broker.bindCloudletToVm(cloudletList.get(i).getCloudletId(), vmList.get(i % vmList.size()).getId()); // ربط الطلب i بـ VM بالتناوب (Round Robin)
        }
        CloudSim.startSimulation(); // تشغيل المحاكاة (هنا يحدث التنفيذ الفعلي)
        List<Cloudlet> results = broker.getCloudletReceivedList(); // جلب الطلبات المنتهية مع نتائجها
        CloudSim.stopSimulation(); // إيقاف المحاكاة
        try {
            NetworkTopology.unmapNode(dc.getId());
        } catch (Exception ignored) {
        } // فك ربط مركز البيانات حتى لا يتعارض مع السيناريو التالي

        try {
            NetworkTopology.unmapNode(broker.getId());
        } catch (Exception ignored) {
        } // فك ربط الـ Broker لنفس السبب
        Log.enable(); // إعادة تفعيل الطباعة في الشاشة
        Collections.sort(results, new Comparator<Cloudlet>() { // ترتيب النتائج حسب رقم الطلب
            public int compare(Cloudlet a, Cloudlet b) { return a.getCloudletId() - b.getCloudletId(); } // المقارنة بالرقم
        });
        ScenarioResult r = new ScenarioResult(); // كائن لحفظ نتائج هذا السيناريو
        r.name = scenario;
        r.vmConfig = cfg.name;
        r.cloudletSched = schedName;
        r.vmPolicy = mode.toString(); // حفظ أسماء السيناريو
        r.vmCount = cfg.count; // حفظ عدد الـ VMs
        r.hostsUsed = new HashSet<Integer>(policyHolder[0].placement.values()).size(); // عدد الـ Hosts المختلفة المستخدمة فعلاً
        double sumExec = 0;
        double sumWait = 0;
        double makespan = 0; // مجاميع زمن التنفيذ والانتظار وزمن الإنجاز الكلي
        for (Cloudlet c : results) { // المرور على كل طلب منتهٍ
            boolean ok = c.getCloudletStatus() == Cloudlet.SUCCESS; // هل نجح الطلب؟
            if (ok) r.success++; // نزيد عدد الطلبات الناجحة
            double exec = c.getActualCPUTime(); // زمن المعالج الفعلي للطلب (Execution Time)
            double wait = c.getWaitingTime(); // زمن انتظار الطلب قبل التنفيذ (Waiting Time)
    
        // التكلفة = زمن المعالج × سعر الثانية + البيانات المنقولة × سعر الشبكة
            double cpu = exec * COST_PER_SEC; // تكلفة المعالجة
            double bw = (c.getCloudletFileSize() + c.getCloudletOutputSize()) * COST_PER_BW; // تكلفة نقل بيانات الطلب (دخل + خرج)
            double cost = cpu + bw; // تكلفة هذا الطلب كاملة
            r.cpuCost += cpu;
            r.bwCost += bw; // جمعها ضمن تكاليف السيناريو

            sumExec += exec;
            sumWait += wait; // جمع الأزمنة لحساب المتوسط
            makespan = Math.max(makespan, c.getFinishTime()); // أكبر وقت انتهاء = زمن إنجاز كل الطلبات
            Integer hostId = policyHolder[0].placement.get(c.getVmId()); // معرفة الـ Host التي نُفّذ عليها الطلب
            detail.println(String.format(Locale.US, "%s,%d,%s,%d,%d,%.2f,%.2f,%.2f,%.2f,%.2f,%s", // كتابة سطر الطلب في results.csv
                scenario, c.getCloudletId(), TEAMS[c.getCloudletId() % 3], c.getVmId(),
                hostId == null ? -1 : hostId, // إذا لم نجد Host نكتب -1
                c.getExecStartTime(), c.getFinishTime(), exec, wait, cost, // وقت البدء والانتهاء والتنفيذ والانتظار والتكلفة
                ok ? "SUCCESS" : "FAILED")); // حالة الطلب نجاح أو فشل
        }
        int n = Math.max(1, results.size()); // عدد الطلبات (لا يقل عن 1 لتفادي القسمة على صفر)
        r.avgExec = sumExec / n; // متوسط زمن التنفيذ
        r.avgWait = sumWait / n; // متوسط زمن الانتظار
        r.makespan = makespan; // زمن الإنجاز الكلي
        double capacity = cfg.count * cfg.mips * cfg.pes * Math.max(makespan, 1e-9); // القدرة الكلية المتاحة = مجموع MIPS × الزمن
        r.utilization = Math.min(100.0, 100.0 * totalMI / capacity); // استخدام المعالج % = الشغل المنجز ÷ القدرة المتاحة

        // تكاليف موارد الـ VMs (الذاكرة والتخزين والشبكة)
        r.memCost = cfg.count * cfg.ram * COST_PER_MEM; // تكلفة الذاكرة لكل الـ VMs
        r.storageCost = cfg.count * cfg.size * COST_PER_STORAGE; // تكلفة التخزين لكل الـ VMs
        r.bwCost += cfg.count * cfg.bw * COST_PER_BW; // إضافة تكلفة Bandwidth الـ VMs إلى تكلفة نقل البيانات
        r.totalCost = r.cpuCost + r.memCost + r.storageCost + r.bwCost; // التكلفة الكلية للسيناريو
        return r; // إرجاع النتيجة
    }

    // ------------------------------------------------------------------
    // دالة تنشئ مركز البيانات (Datacenter) بأربع Hosts

    static Datacenter createDatacenter(String name, Mode mode, CustomVmAllocationPolicy[] holder) {
        List<Host> hostList = new ArrayList<Host>(); // قائمة الـ Hosts
        for (int h = 0; h < 4; h++) { // إنشاء 4 Hosts
            List<Pe> peList = new ArrayList<Pe>(); // قائمة معالجات هذه الـ Host
            for (int p = 0; p < 4; p++) peList.add(new Pe(p, new PeProvisionerSimple(2000))); // 4 معالجات، سرعة كل واحد 2000 MIPS
            hostList.add(new Host(h, // رقم الـ Host
                new RamProvisionerSimple(16384), // ذاكرة 16384 MB
                new BwProvisionerSimple(100000), // عرض نطاق 100000
                1000000L, // تخزين 1,000,000 MB
                peList, // قائمة المعالجات
                new VmSchedulerTimeShared(peList))); // طريقة مشاركة المعالجات بين الـ VMs (TimeShared)
        }
        DatacenterCharacteristics ch = new DatacenterCharacteristics( // مواصفات مركز البيانات
            "x86", "Linux", "Xen", hostList, 3.0, // المعمارية والنظام والـ Hypervisor والـ Hosts والمنطقة الزمنية
            COST_PER_SEC, COST_PER_MEM, COST_PER_STORAGE, COST_PER_BW); // أسعار الموارد الأربعة
        holder[0] = new CustomVmAllocationPolicy(hostList, mode); // إنشاء سياسة التوزيع وحفظها لنستخدمها لاحقاً
        try {
            return new Datacenter(name, ch, holder[0], new LinkedList<Storage>(), 0); // إنشاء مركز البيانات وإرجاعه
        } catch (Exception e) {
            throw new RuntimeException(e); // عند حدوث خطأ نوقف البرنامج
        }
    }

    // ------------------------------------------------------------------
    /** دالة تكتب ملف الشبكة (BRITE) الذي يقرؤه CloudSim: 9 عقد و 8 وصلات. */

    static void writeTopologyFile() throws Exception {
        PrintWriter w = new PrintWriter(new FileWriter(TOPOLOGY_FILE)); // فتح ملف الشبكة للكتابة
        w.println("Topology: ( " + NODES.length + " Nodes, " + EDGES.length + " Edges )"); // سطر العنوان: عدد العقد والوصلات
        w.println("Model (1): SpeedyShop tree topology"); // سطر وصف النموذج (شبكة شجرية)
        w.println(); // سطر فارغ
        w.println("Nodes: ( " + NODES.length + " )"); // بداية قسم العقد
        int[][] xy = {{0, 0}, {10, 0}, {20, 0}, {30, 10}, {30, -10}, {40, 15}, {40, 5}, {40, -5}, {40, -15}}; // إحداثيات كل عقدة (x, y)
        for (int i = 0; i < NODES.length; i++) { // كتابة كل عقدة
            w.println(i + " " + xy[i][0] + " " + xy[i][1] + " -1 -1 -1 RT_NODE"); // رقم العقدة ثم x ثم y ثم بقية الحقول
        }
        w.println(); // سطر فارغ
        w.println("Edges: ( " + EDGES.length + " ):"); // بداية قسم الوصلات
        for (double[] e : EDGES) { // كتابة كل وصلة
            w.println(String.format(Locale.US, "%d %d %d %.1f %.4f %.1f -1 -1 E_RT U", // رقم الوصلة، من، إلى، الطول، التأخير، السرعة
                (int) e[0], (int) e[1], (int) e[2], 10.0, e[3], e[4]));
        }
        w.close(); // إغلاق الملف وحفظه
    }
}
