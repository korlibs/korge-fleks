package korlibs.korge.fleks.entity.behavior


// ---------- Lightweight Behavior Tree primitives ---------------------------------------------------------------------

enum class BTStatus { Success, Failure, Running, BreakWithSuccess, BreakWithFailure }

interface BTNode {
    fun tick(): BTStatus
}

/**
 * A simple leaf node that always returns success. This can be used as a placeholder or a default node in the behavior tree.
 */
class EmptyTreeNode : BTNode {
    override fun tick(): BTStatus = BTStatus.Success
}

/**
 * First Composite Node: A selector node (symbol: [?]) that ticks its children in order and returns success on the
 * first child that succeeds, failure if all children failed, and running if any child is still running.
 */
class SelectorNode(vararg children: BTNode) : BTNode {
    private val children: List<BTNode>

    init {
        if (children.isEmpty()) {
            println("ERROR: BTree - SelectorNode must have at least one child")
            this.children = emptyList()
        } else {
            // Create a list of children from the vararg parameter. We use a vararg parameter for convenience when constructing the behavior tree.
            this.children = children.toList()
        }
    }

    override fun tick(): BTStatus {
        children.forEach { child ->
            when (child.tick()) {
                BTStatus.Success -> return BTStatus.Success
                BTStatus.Running -> return BTStatus.Running
                BTStatus.Failure -> {}
                BTStatus.BreakWithSuccess -> return BTStatus.BreakWithSuccess
                BTStatus.BreakWithFailure -> return BTStatus.BreakWithFailure
            }
        }
        //println("WARNING: SelectorNode '${this::class.simpleName}' failed all children")

        return BTStatus.Failure
    }
}


/**
 * Second Composite Node: A sequence node (symbol: [->]) that ticks its children in order and returns failure on the
 * first child that fails, success if all children succeed, and running if any child is still running.
 */
class SequenceNode(vararg children: BTNode) : BTNode {
    private val children: List<BTNode>

    init {
        if (children.isEmpty()) {
            println("ERROR: BTree - SequenceNode must have at least one child")
            this.children = emptyList()
        } else {
            // Create a list of children from the vararg parameter. We use a vararg parameter for convenience when constructing the behavior tree.
            this.children = children.toList()
        }
    }

    override fun tick(): BTStatus {
        children.forEach { child ->
            when (child.tick()) {
                BTStatus.Success -> {}
                BTStatus.Failure -> return BTStatus.Failure
                BTStatus.Running -> return BTStatus.Running
                BTStatus.BreakWithSuccess -> return BTStatus.BreakWithSuccess
                BTStatus.BreakWithFailure -> return BTStatus.BreakWithFailure
            }
        }
        return BTStatus.Success
    }

}

/**
 * Decorator Nodes: A node that wraps a single child and modifies its behavior. For example, an inverter node
 * (symbol: [!]) that inverts the success/failure status of its child, or a repeater node (symbol: [*]) that repeats
 * its child a certain number of times or until a certain condition is met.
 *
 * TODO: Implement when needed
 */

/**
 * Decorator Nodes: A repeater node (symbol: [*]) that repeats its child a certain number of times or until a certain
 * condition is met.
 */
class RepeaterNode(private val times: () -> Int, private var child: BTNode) : BTNode {
    override fun tick(): BTStatus {
        val times = times.invoke()
        repeat(times) {
            when (child.tick()) {
                BTStatus.Success -> {}
                BTStatus.Failure -> return BTStatus.Failure
                BTStatus.Running -> return BTStatus.Running
                BTStatus.BreakWithSuccess -> return BTStatus.BreakWithSuccess
                BTStatus.BreakWithFailure -> return BTStatus.BreakWithFailure
            }
        }
        return BTStatus.Success
    }
}

/**
 * Decorator Nodes: A repeater node (symbol: [*]) that repeats its child a certain number of times or until a certain
 * condition is met.
 */
class SequenceRepeaterNode(private val times: () -> Int, vararg children: BTNode) : BTNode {
    private val children: List<BTNode>

    init {
        if (children.isEmpty()) {
            println("ERROR: BTree - SequenceRepeaterNode must have at least one child")
            this.children = emptyList()
        } else {
            // Create a list of children from the vararg parameter. We use a vararg parameter for convenience when constructing the behavior tree
            this.children = children.toList()
        }
    }

    override fun tick(): BTStatus {
        val times = times.invoke()
        repeat(times) {
            children.forEach { child ->
                when (child.tick()) {
                    BTStatus.Success -> {}  // On success continue with next child
                    BTStatus.Failure -> return BTStatus.Failure
                    BTStatus.Running -> return BTStatus.Running
                    BTStatus.BreakWithSuccess -> return BTStatus.Success  // Break loop
                    BTStatus.BreakWithFailure -> return BTStatus.Failure  // Break loop
                }
            }
        }
        return BTStatus.Success
    }
}

/**
 * First Leaf Nodes: An action node that perform an action and return always success, and
 * Condition nodes that evaluate a condition and return success if true, failure if false, and possibly running if
 * the condition is still being evaluated (e.g., waiting for a timer or an event). These nodes will directly
 * manipulate the blackboard to read/write values needed for the behavior tree logic.
 */
class ActionSuccessNode(private val action: () -> Unit) : BTNode {
    override fun tick(): BTStatus {
        action.invoke()
        return BTStatus.Success
    }
}

class ActionNode(private val action: () -> BTStatus) : BTNode {
    override fun tick(): BTStatus {
        return action.invoke()
    }
}

/**
 * Second Leaf Node: A condition node that runs an action, evaluates a condition within it and returns success if true, failure if false.
 *
 * Note: For simplicity, we assume conditions are evaluated instantly and do not return Running.
 */
class ConditionNode(private val condAction: () -> Boolean) : BTNode {
    override fun tick(): BTStatus {
        return if (condAction.invoke()) BTStatus.Success else BTStatus.Failure
    }
}
