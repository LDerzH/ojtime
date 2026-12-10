#include <iostream>
using namespace std;

int main() {
    int chinese, math;
    cin >> chinese >> math;

    bool chineseFailed = (chinese < 60);
    bool mathFailed = (math < 60);

    // 两个判断的结果不一样，就恰好有一门不及格。
    if (chineseFailed != mathFailed) {
        cout << 1;
    } else {
        cout << 0;
    }
    cout << '\n';
    return 0;
}
