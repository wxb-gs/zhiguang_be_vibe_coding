import json
import os
import enum
from datetime import datetime
from abc import ABC, abstractmethod
from typing import List, Optional, Dict, Any, Union

# ==========================================
# 1. 自定义异常与配置 (Singleton)
# ==========================================

class LeaveSystemError(Exception):
    """系统业务逻辑异常基类"""
    pass

class Config:
    """全局配置单例"""
    _instance = None
    def __new__(cls):
        if cls._instance is None:
            cls._instance = super(Config, cls).__new__(cls)
            cls._instance.app_name = "Enterprise Leave System"
            cls._instance.version = "2.0.0"
            cls._instance.storage_type = "memory"  # 可选: memory, json
        return cls._instance

# ==========================================
# 2. 模型层 (Models)
# ==========================================

class LeaveStatus(enum.Enum):
    PENDING = "PENDING"
    APPROVED = "APPROVED"
    REJECTED = "REJECTED"

class LeaveRequest:
    """请假申请实体
    
    Attributes:
        id: 申请唯一标识
        employee_name: 申请人姓名
        days: 请假天数
        reason: 请假原因
        status: 当前审批状态
    """
    def __init__(self, req_id: int, name: str, days: float, reason: str, 
                 status: LeaveStatus = LeaveStatus.PENDING):
        self.id = req_id
        self.employee_name = name
        self.days = days
        self.reason = reason
        self.status = status
        self.created_at = datetime.now().strftime("%Y-%m-%d %H:%M")

    def to_dict(self) -> Dict[str, Any]:
        return {
            "id": self.id,
            "name": self.employee_name,
            "days": self.days,
            "reason": self.reason,
            "status": self.status.value,
            "created_at": self.created_at
        }

# ==========================================
# 3. 数据访问层 (Repository + Strategy Pattern)
# ==========================================

class StorageStrategy(ABC):
    """存储策略抽象基类"""
    @abstractmethod
    def save(self, request: LeaveRequest): pass
    @abstractmethod
    def get_all(self) -> List[LeaveRequest]: pass
    @abstractmethod
    def update(self, request: LeaveRequest): pass

class MemoryStorage(StorageStrategy):
    """内存存储策略"""
    def __init__(self):
        self._data: Dict[int, LeaveRequest] = {}

    def save(self, request: LeaveRequest):
        self._data[request.id] = request

    def get_all(self) -> List[LeaveRequest]:
        return list(self._data.values())

    def update(self, request: LeaveRequest):
        self._data[request.id] = request

# ==========================================
# 4. 业务逻辑层 (Service)
# ==========================================

class LeaveService:
    """业务逻辑服务层"""
    def __init__(self, storage: StorageStrategy):
        self.storage = storage
        self._next_id = 101

    def apply_leave(self, name: str, days: str, reason: str) -> int:
        """处理请假申请逻辑
        
        Args:
            name: 员工姓名
            days: 天数字符串
            reason: 原因
            
        Returns:
            生成的申请ID
            
        Raises:
            LeaveSystemError: 当输入校验失败时抛出
        """
        try:
            d = float(days)
            if d <= 0: raise ValueError
        except ValueError:
            raise LeaveSystemError("❌ 错误：请假天数必须是大于 0 的数字。")

        if not name.strip() or not reason.strip():
            raise LeaveSystemError("❌ 错误：姓名和原因不能为空。")

        new_req = LeaveRequest(self._next_id, name, d, reason)
        self.storage.save(new_req)
        self._next_id += 1
        return new_req.id

    def approve_leave(self, req_id: int, approved: bool):
        """审批逻辑"""
        all_reqs = self.storage.get_all()
        target = next((r for r in all_reqs if r.id == req_id), None)
        
        if not target:
            raise LeaveSystemError(f"❌ 错误：未找到 ID 为 {req_id} 的申请。")
        
        if target.status != LeaveStatus.PENDING:
            raise LeaveSystemError(f"❌ 错误：申请 {req_id} 已经处理过，无法重复操作。")

        target.status = LeaveStatus.APPROVED if approved else LeaveStatus.REJECTED
        self.storage.update(target)

# ==========================================
# 5. 表现层 (CLI UI - 模拟 Rich 效果)
# ==========================================

class ConsoleUI:
    """负责终端渲染与交互"""
    BLUE = '\033[94m'
    GREEN = '\033[92m'
    YELLOW = '\033[93m'
    RED = '\033[91m'
    ENDC = '\033[0m'
    BOLD = '\033[1m'

    @staticmethod
    def print_header(text: str):
        print(f"\n{ConsoleUI.BLUE}{ConsoleUI.BOLD}=== {text} ==={ConsoleUI.ENDC}")

    @staticmethod
    def display_table(requests: List[LeaveRequest]):
        if not requests:
            print(f"{ConsoleUI.YELLOW}暂无记录{ConsoleUI.ENDC}")
            return

        line = "+" + "-"*6 + "+" + "-"*12 + "+" + "-"*6 + "+" + "-"*10 + "+" + "-"*15 + "+"
        print(line)
        print(f"| {'ID':<4} | {'姓名':<10} | {'天数':<4} | {'状态':<8} | {'原因':<13} |")
        print(line)
        for r in requests:
            color = ConsoleUI.GREEN if r.status == LeaveStatus.APPROVED else \
                    ConsoleUI.RED if r.status == LeaveStatus.REJECTED else ""
            status_str = f"{color}{r.status.value}{ConsoleUI.ENDC}"
            print(f"| {r.id:<4} | {r.employee_name:<10} | {r.days:<4} | {status_str:<17} | {r.reason:<13} |")
        print(line)

# ==========================================
# 6. 主程序入口
# ==========================================

def main():
    config = Config()
    service = LeaveService(MemoryStorage())
    ui = ConsoleUI()

    while True:
        ui.print_header(f"{config.app_name} v{config.version}")
        print("1. [员工] 提交申请")
        print("2. [员工] 我的申请查询")
        print("3. [经理] 待办审批列表")
        print("4. [经理] 执行审批操作")
        print("q. 退出系统")
        
        choice = input("\n请选择功能: ").lower()

        try:
            if choice == '1':
                name = input("姓名: ")
                days = input("天数: ")
                reason = input("原因: ")
                rid = service.apply_leave(name, days, reason)
                print(f"{ui.GREEN}✅ 提交成功！申请 ID: {rid}{ui.ENDC}")
            
            elif choice == '2':
                name = input("输入姓名查询: ")
                reqs = [r for r in service.storage.get_all() if r.employee_name == name]
                ui.display_table(reqs)

            elif choice == '3':
                pending = [r for r in service.storage.get_all() if r.status == LeaveStatus.PENDING]
                ui.display_table(pending)

            elif choice == '4':
                rid = int(input("输入审批 ID: "))
                action = input("批准 (y) / 驳回 (n): ").lower()
                service.approve_leave(rid, action == 'y')
                print(f"{ui.GREEN}✅ 操作已成功同步{ui.ENDC}")

            elif choice == 'q':
                break
        except LeaveSystemError as e:
            print(f"{ui.RED}{e}{ui.ENDC}")
        except ValueError:
            print(f"{ui.RED}❌ 错误：输入格式非法。{ui.ENDC}")

# ==========================================
# 7. 单元测试 (Pytest 风格)
# ==========================================

def test_leave_logic():
    """简单的单元测试函数"""
    storage = MemoryStorage()
    svc = LeaveService(storage)
    
    # 测试提交
    rid = svc.apply_leave("Alice", "3", "Sick leave")
    assert len(storage.get_all()) == 1
    assert storage.get_all()[0].employee_name == "Alice"
    
    # 测试审批
    svc.approve_leave(rid, True)
    assert storage.get_all()[0].status == LeaveStatus.APPROVED
    
    print("✨ 所有内部单元测试通过！")

if __name__ == "__main__":
    # 运行测试
    test_leave_logic()
    # 启动应用
    main()